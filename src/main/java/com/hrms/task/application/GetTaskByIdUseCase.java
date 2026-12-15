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
    private final CreateTaskUseCase createTaskUseCase; // reuse base mapper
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

        if (accessScope != null) {
            if (userEmail == null || userEmail.isBlank()) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
            }
            Employee viewer = accessScope.currentUser(userEmail);
            accessScope.assertCanViewTask(viewer, task);
        }

        // base fields
        TaskResponse r = createTaskUseCase.mapToResponse(task);

        // comments
        List<CommentResponse> comments = commentRepo
                .findByTaskOrderByCreatedAtAsc(task)
                .stream()
                .map(this::mapComment)
                .toList();
        r.setComments(comments);

        // subtasks (children)
        List<TaskResponse> subtasks = taskRepo
                .findByParentTaskAndIsDeletedFalse(task)
                .stream()
                .map(createTaskUseCase::mapToResponse)
                .toList();
        r.setSubtasks(subtasks);

        // active change request (PENDING only)
        Optional<TaskChangeRequest> cr = changeRequestRepo
                .findTopByTaskAndStatusOrderByCreatedAtDesc(task, "PENDING");
        cr.ifPresent(c -> r.setChangeRequest(mapChangeRequest(c)));

        return r;
    }

    private CommentResponse mapComment(TaskComment c) {
        CommentResponse cr = new CommentResponse();
        cr.setId(c.getId());
        cr.setAuthor(c.getCreatedBy().getFirstName() + " " + c.getCreatedBy().getLastName());
        cr.setComment(c.getComment());
        cr.setCreatedAt(c.getCreatedAt());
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