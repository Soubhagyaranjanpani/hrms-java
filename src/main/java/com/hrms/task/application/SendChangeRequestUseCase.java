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
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;

@Service
public class SendChangeRequestUseCase {

    private final TaskRepository taskRepo;
    private final TaskChangeRequestRepository changeRequestRepo;
    private final AccessScopeService accessScope;

    public SendChangeRequestUseCase(
            TaskRepository taskRepo,
            TaskChangeRequestRepository changeRequestRepo) {
        this(taskRepo, changeRequestRepo, null);
    }

    @Autowired
    public SendChangeRequestUseCase(
            TaskRepository taskRepo,
            TaskChangeRequestRepository changeRequestRepo,
            AccessScopeService accessScope) {
        this.taskRepo = taskRepo;
        this.changeRequestRepo = changeRequestRepo;
        this.accessScope = accessScope;
    }

    public String execute(Long taskId, TaskChangeRequestDto dto) {
        return executeInternal(taskId, dto, null);
    }

    public String execute(Long taskId, TaskChangeRequestDto dto, String userEmail) {
        return executeInternal(taskId, dto, userEmail);
    }

    private String executeInternal(Long taskId, TaskChangeRequestDto dto, String userEmail) {

        Task task = taskRepo.findById(taskId)
                .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found"));

        if (accessScope != null) {
            if (userEmail == null || userEmail.isBlank()) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
            }
            Employee actor = accessScope.currentUser(userEmail);
            if (!accessScope.canViewTask(actor, task)) {
                throw accessScope.forbidden("You are not allowed to submit a change request for this task");
            }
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
        cr.setReason(dto.getReason());
        cr.setRequestedDeadline(dto.getRequestedDeadline());
        cr.setStatus("PENDING");
        cr.setCreatedAt(LocalDateTime.now());

        changeRequestRepo.save(cr);

        // move task to CHANGE_REQUESTED status
        task.setStatus(TaskStatus.CHANGE_REQUESTED);
        task.setUpdatedAt(LocalDateTime.now());
        taskRepo.save(task);

        return "Change request submitted";
    }
}
