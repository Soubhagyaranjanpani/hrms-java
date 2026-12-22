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
public class ApproveChangeRequestUseCase {

    private final TaskRepository taskRepo;
    private final TaskChangeRequestRepository changeRequestRepo;
    private final TaskLeaveOverlapValidator leaveOverlapValidator;
    private final AccessScopeService accessScope;
    private final TaskActivityService activityService;
    private final TaskNotificationService notificationService;
    private final TaskPerformanceService performanceService;

    public ApproveChangeRequestUseCase(
            TaskRepository taskRepo,
            TaskChangeRequestRepository changeRequestRepo,
            TaskLeaveOverlapValidator leaveOverlapValidator) {
        this(taskRepo, changeRequestRepo, leaveOverlapValidator, null, null, null, null);
    }

    public ApproveChangeRequestUseCase(
            TaskRepository taskRepo,
            TaskChangeRequestRepository changeRequestRepo,
            TaskLeaveOverlapValidator leaveOverlapValidator,
            AccessScopeService accessScope,
            TaskActivityService activityService,
            TaskNotificationService notificationService) {
        this(taskRepo, changeRequestRepo, leaveOverlapValidator, accessScope, activityService, notificationService, null);
    }

    @Autowired
    public ApproveChangeRequestUseCase(
            TaskRepository taskRepo,
            TaskChangeRequestRepository changeRequestRepo,
            TaskLeaveOverlapValidator leaveOverlapValidator,
            AccessScopeService accessScope,
            TaskActivityService activityService,
            TaskNotificationService notificationService,
            TaskPerformanceService performanceService) {
        this.taskRepo = taskRepo;
        this.changeRequestRepo = changeRequestRepo;
        this.leaveOverlapValidator = leaveOverlapValidator;
        this.accessScope = accessScope;
        this.activityService = activityService;
        this.notificationService = notificationService;
        this.performanceService = performanceService;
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
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found"));

        Employee actor = null;
        if (accessScope != null) {
            if (userEmail == null || userEmail.isBlank()) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
            }
            actor = accessScope.currentUser(userEmail);
            accessScope.assertCanWriteTasks(actor);
            if (!accessScope.canReviewTask(actor, task)
                    || (accessScope.isSame(actor, task.getAssignedTo()) && !accessScope.isAdmin(actor))) {
                throw accessScope.forbidden("Only an authorized reviewer can approve a change request");
            }
        }

        if (task.getStatus() != TaskStatus.CHANGE_REQUESTED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Task is not in CHANGE_REQUESTED status. Current status: " + task.getStatus());
        }

        TaskChangeRequest cr = changeRequestRepo
                .findTopByTaskAndStatusOrderByCreatedAtDesc(task, "PENDING")
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "No pending change request found"));

        if (cr.getRequestedDeadline() != null) {
            if (task.getStartDate() != null && cr.getRequestedDeadline().isBefore(task.getStartDate())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Requested deadline cannot be earlier than start date");
            }
            task.setDueDate(cr.getRequestedDeadline());
            task.setEffectiveDueDate(cr.getRequestedDeadline());
            if (task.getOriginalDueDate() == null) {
                task.setOriginalDueDate(cr.getRequestedDeadline());
            }
            if (leaveOverlapValidator != null) {
                leaveOverlapValidator.assertNoApprovedLeaveOverlap(
                        task.getAssignedTo(), task.getStartDate(), task.getDueDate());
            }
        }

        task.setStatus(TaskStatus.IN_PROGRESS);
        task.setUpdatedAt(LocalDateTime.now());
        taskRepo.save(task);

        cr.setStatus("APPROVED");
        cr.setReviewedBy(actor);
        cr.setResolvedAt(LocalDateTime.now());
        changeRequestRepo.save(cr);

        if (performanceService != null) {
            performanceService.recalculateForTask(task);
        }

        if (activityService != null) {
            activityService.log(task, actor, "CHANGE_REQUEST_APPROVED", "dueDate",
                    cr.getCurrentDueDate() != null ? cr.getCurrentDueDate().toString() : null,
                    task.getDueDate() != null ? task.getDueDate().toString() : null,
                    "Deadline/change request approved");
        }
        if (notificationService != null && task.getAssignedTo() != null) {
            notificationService.notify(task, task.getAssignedTo(), actor, "CHANGE_REQUEST_APPROVED",
                    "Change Request Approved",
                    "Your change request for \"" + task.getTitle() + "\" was approved");
        }

        return "Change request approved";
    }
}
