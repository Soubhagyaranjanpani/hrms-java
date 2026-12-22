package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.task.domain.Task;
import com.hrms.task.domain.TaskComment;
import com.hrms.task.dto.CommentResponse;
import com.hrms.task.infrastructure.TaskCommentRepository;
import com.hrms.task.infrastructure.TaskRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class AddTaskCommentUseCase {

    private final TaskRepository taskRepo;
    private final EmployeeRepository employeeRepo;
    private final TaskCommentRepository commentRepo;
    private final AccessScopeService accessScope;
    private final TaskActivityService activityService;
    private final TaskNotificationService notificationService;

    public AddTaskCommentUseCase(
            TaskRepository taskRepo,
            EmployeeRepository employeeRepo,
            TaskCommentRepository commentRepo) {
        this(taskRepo, employeeRepo, commentRepo, null, null, null);
    }

    @Autowired
    public AddTaskCommentUseCase(
            TaskRepository taskRepo,
            EmployeeRepository employeeRepo,
            TaskCommentRepository commentRepo,
            AccessScopeService accessScope,
            TaskActivityService activityService,
            TaskNotificationService notificationService) {
        this.taskRepo = taskRepo;
        this.employeeRepo = employeeRepo;
        this.commentRepo = commentRepo;
        this.accessScope = accessScope;
        this.activityService = activityService;
        this.notificationService = notificationService;
    }

    @Transactional
    public String execute(Long taskId, String comment, String email) {
        executeWithParent(taskId, comment, null, email);
        return "Comment added";
    }

    @Transactional
    public CommentResponse executeWithParent(Long taskId, String comment, Long parentCommentId, String email) {
        if (comment == null || comment.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Comment cannot be blank");
        }

        Task task = taskRepo.findById(taskId)
                .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found"));

        Employee emp = employeeRepo.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Employee not found"));

        if (accessScope != null) {
            accessScope.assertNotHrReadOnly(emp);
            accessScope.assertCanViewTask(emp, task);
        }

        TaskComment c = new TaskComment();
        c.setTask(task);
        c.setCreatedBy(emp);
        c.setParentCommentId(parentCommentId);
        c.setComment(comment.trim());
        c.setIsEdited(false);
        c.setIsDeleted(false);
        c.setCreatedAt(LocalDateTime.now());
        TaskComment saved = commentRepo.save(c);

        if (activityService != null) {
            activityService.log(task, emp, "COMMENT_ADDED", "comment", null, saved.getComment(),
                    emp.getFullName() + " added a comment");
        }
        if (notificationService != null) {
            if (task.getAssignedTo() != null) {
                notificationService.notify(task, task.getAssignedTo(), emp, "COMMENT_ADDED",
                        "New Comment", emp.getFullName() + " commented on \"" + task.getTitle() + "\"");
            }
            if (task.getAssignedBy() != null) {
                notificationService.notify(task, task.getAssignedBy(), emp, "COMMENT_ADDED",
                        "New Comment", emp.getFullName() + " commented on \"" + task.getTitle() + "\"");
            }
        }
        return map(saved, emp);
    }

    @Transactional(readOnly = true)
    public List<CommentResponse> list(Long taskId, String email) {
        Task task = taskRepo.findById(taskId)
                .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found"));
        Employee viewer = accessScope != null ? accessScope.currentUser(email) : null;
        if (accessScope != null && viewer != null) {
            accessScope.assertCanViewTask(viewer, task);
        }
        return commentRepo.findActiveByTaskOrderByCreatedAtAsc(task).stream()
                .map(c -> map(c, viewer))
                .toList();
    }

    @Transactional
    public CommentResponse edit(Long commentId, String commentText, String email) {
        if (commentText == null || commentText.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Comment cannot be blank");
        }
        TaskComment c = commentRepo.findById(commentId)
                .filter(x -> !Boolean.TRUE.equals(x.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Comment not found"));
        Employee actor = accessScope.currentUser(email);
        accessScope.assertNotHrReadOnly(actor);
        if (c.getCreatedBy() == null || !c.getCreatedBy().getId().equals(actor.getId())) {
            throw accessScope.forbidden("Only the comment author can edit this comment");
        }
        c.setComment(commentText.trim());
        c.setIsEdited(true);
        c.setUpdatedAt(LocalDateTime.now());
        return map(commentRepo.save(c), actor);
    }

    @Transactional
    public void delete(Long commentId, String email) {
        TaskComment c = commentRepo.findById(commentId)
                .filter(x -> !Boolean.TRUE.equals(x.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Comment not found"));
        Employee actor = accessScope.currentUser(email);
        accessScope.assertNotHrReadOnly(actor);
        boolean isAuthor = c.getCreatedBy() != null && c.getCreatedBy().getId().equals(actor.getId());
        if (!isAuthor && !accessScope.isAdmin(actor)) {
            throw accessScope.forbidden("You are not allowed to delete this comment");
        }
        c.setIsDeleted(true);
        c.setUpdatedAt(LocalDateTime.now());
        commentRepo.save(c);
    }

    private CommentResponse map(TaskComment c, Employee viewer) {
        CommentResponse cr = new CommentResponse();
        cr.setId(c.getId());
        cr.setParentCommentId(c.getParentCommentId());
        if (c.getCreatedBy() != null) {
            cr.setAuthorId(c.getCreatedBy().getId());
            cr.setAuthor(c.getCreatedBy().getFullName());
        }
        cr.setComment(c.getComment());
        cr.setIsEdited(Boolean.TRUE.equals(c.getIsEdited()));
        cr.setCreatedAt(c.getCreatedAt());
        cr.setUpdatedAt(c.getUpdatedAt());
        boolean isAuthor = viewer != null && c.getCreatedBy() != null && viewer.getId().equals(c.getCreatedBy().getId());
        boolean isNotHr = viewer == null || accessScope == null || !accessScope.isHr(viewer);
        cr.setCanEdit(isAuthor && isNotHr);
        cr.setCanDelete((isAuthor || (accessScope != null && viewer != null && accessScope.isAdmin(viewer))) && isNotHr);
        return cr;
    }
}
