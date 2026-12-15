package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.master.domain.Branch;
import com.hrms.master.domain.Department;
import com.hrms.master.infrastructure.BranchRepository;
import com.hrms.master.infrastructure.DepartmentRepository;
import com.hrms.task.domain.Task;
import com.hrms.task.domain.TaskPriority;
import com.hrms.task.dto.TaskResponse;
import com.hrms.task.dto.UpdateTaskRequest;
import com.hrms.task.infrastructure.TaskRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;

@Service
public class UpdateTaskUseCase {

    private final TaskRepository     taskRepo;
    private final EmployeeRepository employeeRepo;
    private final DepartmentRepository departmentRepo;
    private final CreateTaskUseCase  createTaskUseCase; // reuse mapper
    private final TaskLeaveOverlapValidator leaveOverlapValidator;
    private final AccessScopeService accessScope;
    private final BranchRepository branchRepo;

    public UpdateTaskUseCase(
            TaskRepository taskRepo,
            EmployeeRepository employeeRepo,
            DepartmentRepository departmentRepo,
            CreateTaskUseCase createTaskUseCase,
            TaskLeaveOverlapValidator leaveOverlapValidator) {
        this(taskRepo, employeeRepo, departmentRepo, createTaskUseCase, leaveOverlapValidator, null, null);
    }

    @Autowired
    public UpdateTaskUseCase(
            TaskRepository taskRepo,
            EmployeeRepository employeeRepo,
            DepartmentRepository departmentRepo,
            CreateTaskUseCase createTaskUseCase,
            TaskLeaveOverlapValidator leaveOverlapValidator,
            AccessScopeService accessScope,
            BranchRepository branchRepo) {
        this.taskRepo = taskRepo;
        this.employeeRepo = employeeRepo;
        this.departmentRepo = departmentRepo;
        this.createTaskUseCase = createTaskUseCase;
        this.leaveOverlapValidator = leaveOverlapValidator;
        this.accessScope = accessScope;
        this.branchRepo = branchRepo;
    }

    /**
     * Works for BOTH main tasks and subtasks.
     */
    public TaskResponse execute(Long taskId, UpdateTaskRequest req) {
        return executeInternal(null, taskId, req, null);
    }

    public TaskResponse execute(Long taskId, UpdateTaskRequest req, String userEmail) {
        return executeInternal(null, taskId, req, userEmail);
    }

    public TaskResponse executeSubtask(Long parentTaskId, Long subtaskId, UpdateTaskRequest req, String userEmail) {
        return executeInternal(parentTaskId, subtaskId, req, userEmail);
    }

    private TaskResponse executeInternal(Long expectedParentId, Long taskId, UpdateTaskRequest req, String userEmail) {

        Task task = taskRepo.findById(taskId)
                .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found with id: " + taskId));

        if (expectedParentId != null
                && (task.getParentTask() == null || !expectedParentId.equals(task.getParentTask().getId()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Subtask " + taskId + " does not belong to parent task " + expectedParentId);
        }

        Employee actor = null;
        if (userEmail != null && !userEmail.isBlank() && accessScope != null) {
            actor = accessScope.currentUser(userEmail);
            if (!accessScope.canReviewTask(actor, task)) {
                throw accessScope.forbidden("You are not allowed to edit this task");
            }
        } else if (userEmail == null && expectedParentId != null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }

        // ── only update fields that were actually sent ──
        if (req.getTitle() != null) {
            if (req.getTitle().isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Task title cannot be blank");
            }
            task.setTitle(req.getTitle().trim());
        }

        if (req.getDescription() != null) {
            task.setDescription(req.getDescription().trim());
        }

        if (req.getPriority() != null) {
            task.setPriority(TaskPriority.valueOf(req.getPriority().toUpperCase()));
        }

        if (req.getAssignedToId() != null) {
            Employee assignedTo = employeeRepo.findById(req.getAssignedToId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "Employee not found: " + req.getAssignedToId()));
            if (Boolean.TRUE.equals(assignedTo.getIsDeleted()) || Boolean.FALSE.equals(assignedTo.getIsActive())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Selected employee is inactive or deleted");
            }
            if (actor != null && !accessScope.isSame(task.getAssignedTo(), assignedTo)) {
                accessScope.assertCanAssign(actor, assignedTo);
            }
            task.setAssignedTo(assignedTo);
        }

        if (req.getDepartmentId() != null) {
            Department dept = departmentRepo.findById(req.getDepartmentId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "Department not found: " + req.getDepartmentId()));
            task.setDepartment(dept);
        }

        if (req.getBranchId() != null && branchRepo != null) {
            Branch branch = branchRepo.findById(req.getBranchId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "Branch not found: " + req.getBranchId()));
            task.setBranch(branch);
        }

        if (req.getStartDate() != null) {
            task.setStartDate(req.getStartDate());
        }

        if (req.getDueDate() != null) {
            task.setDueDate(req.getDueDate());
        }

        if (task.getStartDate() != null && task.getDueDate() != null
                && task.getDueDate().isBefore(task.getStartDate())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Due date cannot be earlier than start date");
        }

        boolean scheduleOrAssigneeChanged = req.getAssignedToId() != null
                || req.getStartDate() != null
                || req.getDueDate() != null;
        if (scheduleOrAssigneeChanged && leaveOverlapValidator != null) {
            leaveOverlapValidator.assertNoApprovedLeaveOverlap(
                    task.getAssignedTo(), task.getStartDate(), task.getDueDate());
        }

        if (req.getEffort() != null) {
            task.setEffort(req.getEffort());
        }

        if (req.getTags() != null) {
            task.setTags(req.getTags());
        }

        if (req.getProgress() != null) {
            if (req.getProgress() < 0 || req.getProgress() > 100) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Progress must be between 0 and 100");
            }
            task.setProgress(req.getProgress());
        }

        task.setUpdatedAt(LocalDateTime.now());

        return createTaskUseCase.mapToResponse(taskRepo.save(task));
    }
}