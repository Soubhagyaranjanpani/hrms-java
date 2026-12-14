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
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;

@Service
public class ApproveChangeRequestUseCase {

    private final TaskRepository taskRepo;
    private final TaskChangeRequestRepository changeRequestRepo;
    private final TaskLeaveOverlapValidator leaveOverlapValidator;
    private final AccessScopeService accessScope;

    public ApproveChangeRequestUseCase(
            TaskRepository taskRepo,
            TaskChangeRequestRepository changeRequestRepo,
            TaskLeaveOverlapValidator leaveOverlapValidator) {
        this(taskRepo, changeRequestRepo, leaveOverlapValidator, null);
    }

    @Autowired
    public ApproveChangeRequestUseCase(
            TaskRepository taskRepo,
            TaskChangeRequestRepository changeRequestRepo,
            TaskLeaveOverlapValidator leaveOverlapValidator,
            AccessScopeService accessScope) {
        this.taskRepo = taskRepo;
        this.changeRequestRepo = changeRequestRepo;
        this.leaveOverlapValidator = leaveOverlapValidator;
        this.accessScope = accessScope;
    }

    public String execute(Long taskId) {
        return executeInternal(taskId, null);
    }

    public String execute(Long taskId, String userEmail) {
        return executeInternal(taskId, userEmail);
    }

    private String executeInternal(Long taskId, String userEmail) {

        Task task = taskRepo.findById(taskId)
                .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found"));

        if (userEmail != null && !userEmail.isBlank() && accessScope != null) {
            Employee actor = accessScope.currentUser(userEmail);
            if (!accessScope.canReviewTask(actor, task)
                    || (accessScope.isSame(actor, task.getAssignedTo()) && !accessScope.isPrivileged(actor))) {
                throw accessScope.forbidden("Only an authorized reviewer can approve a change request");
            }
        }

        TaskChangeRequest cr = changeRequestRepo
                .findTopByTaskAndStatusOrderByCreatedAtDesc(task, "PENDING")
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "No pending change request found"));

        // apply the new deadline if requested
        if (cr.getRequestedDeadline() != null) {
            if (task.getStartDate() != null && cr.getRequestedDeadline().isBefore(task.getStartDate())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Requested deadline cannot be earlier than start date");
            }
            task.setDueDate(cr.getRequestedDeadline());
            if (leaveOverlapValidator != null) {
                leaveOverlapValidator.assertNoApprovedLeaveOverlap(
                        task.getAssignedTo(), task.getStartDate(), task.getDueDate());
            }
        }

        // move task back to IN_PROGRESS
        task.setStatus(TaskStatus.IN_PROGRESS);
        task.setUpdatedAt(LocalDateTime.now());
        taskRepo.save(task);

        // resolve the change request
        cr.setStatus("APPROVED");
        cr.setResolvedAt(LocalDateTime.now());
        changeRequestRepo.save(cr);

        return "Change request approved";
    }
}
