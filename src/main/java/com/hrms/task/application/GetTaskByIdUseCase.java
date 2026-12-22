package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.task.domain.Task;
import com.hrms.task.domain.TaskChangeRequest;
import com.hrms.task.domain.TaskComment;
import com.hrms.task.dto.ChangeRequestResponse;
import com.hrms.task.dto.CommentResponse;
import com.hrms.task.dto.TaskResponse;
import com.hrms.task.infrastructure.TaskChangeRequestRepository;
import com.hrms.task.infrastructure.TaskCommentRepository;
import com.hrms.task.infrastructure.TaskRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

@Service
public class GetTaskByIdUseCase {

    private final TaskRepository taskRepo;
    private final TaskCommentRepository commentRepo;
    private final TaskChangeRequestRepository changeRequestRepo;
    private final CreateTaskUseCase createTaskUseCase;
    private final AccessScopeService accessScope;

    public GetTaskByIdUseCase(
            TaskRepository taskRepo,
            TaskCommentRepository commentRepo,
            TaskChangeRequestRepository changeRequestRepo,
            CreateTaskUseCase createTaskUseCase) {
        this(taskRepo, commentRepo, changeRequestRepo, createTaskUseCase, null);
    }

    @Autowired
    public GetTaskByIdUseCase(
            TaskRepository taskRepo,
            TaskCommentRepository commentRepo,
            TaskChangeRequestRepository changeRequestRepo,
            CreateTaskUseCase createTaskUseCase,
            AccessScopeService accessScope) {
        this.taskRepo = taskRepo;
        this.commentRepo = commentRepo;
        this.changeRequestRepo = changeRequestRepo;
        this.createTaskUseCase = createTaskUseCase;
        this.accessScope = accessScope;
    }

    @Transactional(readOnly = true)
    public TaskResponse execute(Long taskId) {
        return executeInternal(taskId, null);
    }

    @Transactional(readOnly = true)
    public TaskResponse execute(Long taskId, String userEmail) {
        return executeInternal(taskId, userEmail);
    }

    private TaskResponse executeInternal(Long taskId, String userEmail) {
        Task task = taskRepo.findById(taskId)
                .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found"));

        Employee viewer = null;
        if (accessScope != null) {
            if (userEmail == null || userEmail.isBlank()) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
            }
            viewer = accessScope.currentUser(userEmail);
            accessScope.assertCanViewTask(viewer, task);
        }

        TaskResponse r = createTaskUseCase.mapToResponse(task);

        final Employee currentViewer = viewer;
        List<CommentResponse> comments = commentRepo
                .findActiveByTaskOrderByCreatedAtAsc(task)
                .stream()
                .map(c -> mapComment(c, currentViewer))
                .toList();
        r.setComments(comments);
        r.setCommentCount(comments.size());

        List<TaskResponse> subtasks = taskRepo
                .findByParentTaskAndIsDeletedFalse(task)
                .stream()
                .map(createTaskUseCase::mapToResponse)
                .toList();
        r.setSubtasks(subtasks);
        r.setSubtaskCount(subtasks.size());
        r.setCompletedSubtaskCount((int) subtasks.stream().filter(s -> "COMPLETED".equals(s.getStatus())).count());

        Optional<TaskChangeRequest> cr = changeRequestRepo
                .findTopByTaskAndStatusOrderByCreatedAtDesc(task, "PENDING");
        cr.ifPresent(c -> r.setChangeRequest(mapChangeRequest(c)));

        return r;
    }

    private CommentResponse mapComment(TaskComment c, Employee viewer) {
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

    private ChangeRequestResponse mapChangeRequest(TaskChangeRequest c) {
        ChangeRequestResponse res = new ChangeRequestResponse();
        res.setId(c.getId());
        res.setReason(c.getReason());
        res.setRequestedDeadline(c.getRequestedDeadline());
        res.setStatus(c.getStatus());
        res.setCreatedAt(c.getCreatedAt());
        return res;
    }
}
