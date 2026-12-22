package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.task.domain.Task;
import com.hrms.task.domain.TaskChangeRequest;
import com.hrms.task.domain.TaskStatus;
import com.hrms.task.dto.TaskChangeRequestDto;
import com.hrms.task.infrastructure.TaskChangeRequestRepository;
import com.hrms.task.infrastructure.TaskRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;

@Service
public class SendChangeRequestUseCase {

    private final TaskRepository taskRepo;
    private final TaskChangeRequestRepository changeRequestRepo;
    private final AccessScopeService accessScope;
    private final TaskActivityService activityService;
    private final TaskNotificationService notificationService;

    public SendChangeRequestUseCase(
            TaskRepository taskRepo,
            TaskChangeRequestRepository changeRequestRepo) {
        this(taskRepo, changeRequestRepo, null, null, null);
    }

    @Autowired
    public SendChangeRequestUseCase(
            TaskRepository taskRepo,
            TaskChangeRequestRepository changeRequestRepo,
            AccessScopeService accessScope,
            TaskActivityService activityService,
            TaskNotificationService notificationService) {
        this.taskRepo = taskRepo;
        this.changeRequestRepo = changeRequestRepo;
        this.accessScope = accessScope;
        this.activityService = activityService;
        this.notificationService = notificationService;
    }

    @Transactional
    public String execute(Long taskId, TaskChangeRequestDto dto) {
        return executeInternal(taskId, dto, null);
    }

    @Transactional
    public String execute(Long taskId, TaskChangeRequestDto dto, String userEmail) {
        return executeInternal(taskId, dto, userEmail);
    }

    private String executeInternal(Long taskId, TaskChangeRequestDto dto, String userEmail) {
        Task task = taskRepo.findById(taskId)
                .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found"));

        Employee actor = null;
        if (accessScope != null) {
            if (userEmail == null || userEmail.isBlank()) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
            }
            actor = accessScope.currentUser(userEmail);
            accessScope.assertNotHrReadOnly(actor);
            if (!accessScope.isAssignedToTask(actor, task) && !accessScope.canReviewTask(actor, task)) {
                throw accessScope.forbidden("You are not allowed to submit a change request for this task");
            }
        }

        TaskStatus currentStatus = task.getStatus() != null ? task.getStatus() : TaskStatus.PENDING_APPROVAL;
        if (!currentStatus.canTransitionTo(TaskStatus.CHANGE_REQUESTED)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot request changes when task is in " + currentStatus.getDisplayName());
        }

        if (dto == null || ((dto.getReason() == null || dto.getReason().isBlank()) && dto.getRequestedDeadline() == null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Change request reason or requested deadline is required");
        }

        if (dto.getRequestedDeadline() != null && task.getStartDate() != null
                && dto.getRequestedDeadline().isBefore(task.getStartDate())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Requested deadline cannot be earlier than start date");
        }

        TaskChangeRequest cr = new TaskChangeRequest();
        cr.setTask(task);
        cr.setRequestedBy(actor);
        cr.setRequestType(dto.getRequestedDeadline() != null ? "DEADLINE_EXTENSION" : "CHANGE_REQUEST");
        cr.setReason(dto.getReason());
        cr.setCurrentDueDate(task.getDueDate());
        cr.setRequestedDeadline(dto.getRequestedDeadline());
        cr.setStatus("PENDING");
        cr.setCreatedAt(LocalDateTime.now());
        changeRequestRepo.save(cr);

        task.setStatus(TaskStatus.CHANGE_REQUESTED);
        task.setUpdatedAt(LocalDateTime.now());
        taskRepo.save(task);

        if (activityService != null) {
            activityService.log(task, actor, "CHANGES_REQUESTED", "changeRequest", null, dto.getReason(),
                    "Change request submitted: " + (dto.getReason() != null ? dto.getReason() : "Deadline change"));
        }
        if (notificationService != null && task.getAssignedBy() != null) {
            notificationService.notify(task, task.getAssignedBy(), actor, "CHANGE_REQUEST",
                    "Deadline Change Requested",
                    (actor != null ? actor.getFullName() : "Assignee") + " requested a change on \"" + task.getTitle() + "\"");
        }

        return "Change request submitted";
    }
}
