package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.task.domain.Task;
import com.hrms.task.dto.TaskResponse;
import com.hrms.task.infrastructure.TaskAssignmentRepository;
import com.hrms.task.infrastructure.TaskRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
public class GetMyTasksUseCase {

    private final TaskRepository taskRepo;
    private final EmployeeRepository employeeRepo;
    private final CreateTaskUseCase createTaskUseCase;
    private final TaskAssignmentRepository assignmentRepo;

    public GetMyTasksUseCase(
            TaskRepository taskRepo,
            EmployeeRepository employeeRepo,
            CreateTaskUseCase createTaskUseCase) {
        this(taskRepo, employeeRepo, createTaskUseCase, null);
    }

    @Autowired
    public GetMyTasksUseCase(
            TaskRepository taskRepo,
            EmployeeRepository employeeRepo,
            CreateTaskUseCase createTaskUseCase,
            TaskAssignmentRepository assignmentRepo) {
        this.taskRepo = taskRepo;
        this.employeeRepo = employeeRepo;
        this.createTaskUseCase = createTaskUseCase;
        this.assignmentRepo = assignmentRepo;
    }

    @Transactional(readOnly = true)
    public List<TaskResponse> execute(String email) {
        if (email == null || email.isBlank()) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        Employee emp = employeeRepo.findByEmail(email)
                .filter(e -> !Boolean.TRUE.equals(e.getIsDeleted()) && !Boolean.FALSE.equals(e.getIsActive()))
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.UNAUTHORIZED, "User not found"));

        Map<Long, Task> unique = new LinkedHashMap<>();
        for (Task t : taskRepo.findByAssignedToAndIsDeletedFalse(emp)) {
            unique.put(t.getId(), t);
        }
        if (assignmentRepo != null) {
            List<Long> extraIds = assignmentRepo.findActiveTaskIdsByAssigneeId(emp.getId());
            if (!extraIds.isEmpty()) {
                for (Task t : taskRepo.findAllById(extraIds)) {
                    if (!Boolean.TRUE.equals(t.getIsDeleted())) {
                        unique.putIfAbsent(t.getId(), t);
                    }
                }
            }
        }
        List<Task> sorted = unique.values().stream()
                .sorted(Comparator
                        .comparing(Task::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(Task::getId, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
        return createTaskUseCase.mapToResponseBatch(sorted);
    }
}
