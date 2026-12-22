package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.task.domain.Task;
import com.hrms.task.domain.TaskChangeRequest;
import com.hrms.task.domain.TaskStatus;
import com.hrms.task.infrastructure.TaskChangeRequestRepository;
import com.hrms.task.infrastructure.TaskRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;

@Service
public class RejectChangeRequestUseCase {

    private final TaskRepository taskRepo;
    private final TaskChangeRequestRepository changeRequestRepo;
    private final AccessScopeService accessScope;
    private final TaskActivityService activityService;

    public RejectChangeRequestUseCase(
            TaskRepository taskRepo,
            TaskChangeRequestRepository changeRequestRepo) {
        this(taskRepo, changeRequestRepo, null, null);
    }

    @Autowired
    public RejectChangeRequestUseCase(
            TaskRepository taskRepo,
            TaskChangeRequestRepository changeRequestRepo,
            AccessScopeService accessScope,
            TaskActivityService activityService) {
        this.taskRepo = taskRepo;
        this.changeRequestRepo = changeRequestRepo;
        this.accessScope = accessScope;
        this.activityService = activityService;
    }

    @Transactional
    public String execute(Long taskId) {
        return executeInternal(taskId, null);
    }

    @Transactional
    public String execute(Long taskId, String userEmail) {
        return executeInternal(taskId, userEmail);
    }

    private String executeInternal(Long taskId, String userEmail) {
        Task task = taskRepo.findById(taskId)
                .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found with ID: " + taskId));

        Employee actor = null;
        if (accessScope != null) {
            if (userEmail == null || userEmail.isBlank()) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
            }
            actor = accessScope.currentUser(userEmail);
            accessScope.assertCanWriteTasks(actor);
            if (!accessScope.canReviewTask(actor, task)
                    || (accessScope.isSame(actor, task.getAssignedTo()) && !accessScope.isAdmin(actor))) {
                throw accessScope.forbidden("Only an authorized reviewer can reject a change request");
            }
        }

        TaskChangeRequest cr = changeRequestRepo
                .findTopByTaskAndStatusOrderByCreatedAtDesc(task, "PENDING")
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "No pending change request found for task ID: " + taskId));

        if (task.getStatus() != TaskStatus.CHANGE_REQUESTED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    String.format("Task is not in CHANGE_REQUESTED status. Current status: %s",
                            task.getStatus()));
        }

        task.setStatus(TaskStatus.IN_PROGRESS);
        task.setUpdatedAt(LocalDateTime.now());
        taskRepo.save(task);

        cr.setStatus("REJECTED");
        cr.setReviewedBy(actor);
        cr.setResolvedAt(LocalDateTime.now());
        changeRequestRepo.save(cr);

        if (activityService != null) {
            activityService.log(task, actor, "CHANGE_REQUEST_REJECTED", "status",
                    "CHANGE_REQUESTED", "IN_PROGRESS", "Change request rejected; task returned to In Progress");
        }

        return String.format("Change request rejected. Task '%s' moved back to In Progress",
                task.getTitle());
    }
}
