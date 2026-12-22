package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.master.domain.Branch;
import com.hrms.master.domain.Department;
import com.hrms.master.infrastructure.BranchRepository;
import com.hrms.master.infrastructure.DepartmentRepository;
import com.hrms.task.domain.Task;
import com.hrms.task.domain.TaskPriority;
import com.hrms.task.domain.TaskStatus;
import com.hrms.task.dto.BulkTaskUpdateRequest;
import com.hrms.task.dto.TaskResponse;
import com.hrms.task.dto.UpdateTaskRequest;
import com.hrms.task.infrastructure.TaskRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Service
public class UpdateTaskUseCase {

    private final TaskRepository taskRepo;
    private final EmployeeRepository employeeRepo;
    private final DepartmentRepository departmentRepo;
    private final CreateTaskUseCase createTaskUseCase;
    private final TaskLeaveOverlapValidator leaveOverlapValidator;
    private final AccessScopeService accessScope;
    private final BranchRepository branchRepo;
    private final TaskAssignmentSyncService assignmentSync;
    private final TaskActivityService activityService;
    private final TaskNotificationService notificationService;
    private final TaskPerformanceService performanceService;

    public UpdateTaskUseCase(
            TaskRepository taskRepo,
            EmployeeRepository employeeRepo,
            DepartmentRepository departmentRepo,
            CreateTaskUseCase createTaskUseCase,
            TaskLeaveOverlapValidator leaveOverlapValidator) {
        this(taskRepo, employeeRepo, departmentRepo, createTaskUseCase, leaveOverlapValidator,
                null, null, null, null, null, null);
    }

    public UpdateTaskUseCase(
            TaskRepository taskRepo,
            EmployeeRepository employeeRepo,
            DepartmentRepository departmentRepo,
            CreateTaskUseCase createTaskUseCase,
            TaskLeaveOverlapValidator leaveOverlapValidator,
            AccessScopeService accessScope,
            BranchRepository branchRepo) {
        this(taskRepo, employeeRepo, departmentRepo, createTaskUseCase, leaveOverlapValidator,
                accessScope, branchRepo, null, null, null, null);
    }

    public UpdateTaskUseCase(
            TaskRepository taskRepo,
            EmployeeRepository employeeRepo,
            DepartmentRepository departmentRepo,
            CreateTaskUseCase createTaskUseCase,
            TaskLeaveOverlapValidator leaveOverlapValidator,
            AccessScopeService accessScope,
            BranchRepository branchRepo,
            TaskAssignmentSyncService assignmentSync,
            TaskActivityService activityService,
            TaskNotificationService notificationService) {
        this(taskRepo, employeeRepo, departmentRepo, createTaskUseCase, leaveOverlapValidator,
                accessScope, branchRepo, assignmentSync, activityService, notificationService, null);
    }

    @Autowired
    public UpdateTaskUseCase(
            TaskRepository taskRepo,
            EmployeeRepository employeeRepo,
            DepartmentRepository departmentRepo,
            CreateTaskUseCase createTaskUseCase,
            TaskLeaveOverlapValidator leaveOverlapValidator,
            AccessScopeService accessScope,
            BranchRepository branchRepo,
            TaskAssignmentSyncService assignmentSync,
            TaskActivityService activityService,
            TaskNotificationService notificationService,
            TaskPerformanceService performanceService) {
        this.taskRepo = taskRepo;
        this.employeeRepo = employeeRepo;
        this.departmentRepo = departmentRepo;
        this.createTaskUseCase = createTaskUseCase;
        this.leaveOverlapValidator = leaveOverlapValidator;
        this.accessScope = accessScope;
        this.branchRepo = branchRepo;
        this.assignmentSync = assignmentSync;
        this.activityService = activityService;
        this.notificationService = notificationService;
        this.performanceService = performanceService;
    }

    @Transactional
    public TaskResponse execute(Long taskId, UpdateTaskRequest req) {
        return executeInternal(null, taskId, req, null);
    }

    @Transactional
    public TaskResponse execute(Long taskId, UpdateTaskRequest req, String userEmail) {
        return executeInternal(null, taskId, req, userEmail);
    }

    @Transactional
    public TaskResponse executeSubtask(Long parentTaskId, Long subtaskId, UpdateTaskRequest req, String userEmail) {
        return executeInternal(parentTaskId, subtaskId, req, userEmail);
    }

    @Transactional
    public List<TaskResponse> executeBulkUpdate(BulkTaskUpdateRequest req, String userEmail) {
        if (req == null || req.getTaskIds() == null || req.getTaskIds().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "At least one taskId is required");
        }
        List<TaskResponse> updated = new ArrayList<>();
        for (Long id : req.getTaskIds().stream().filter(Objects::nonNull).distinct().toList()) {
            UpdateTaskRequest single = new UpdateTaskRequest();
            single.setPriority(req.getPriority());
            single.setDepartmentId(req.getDepartmentId());
            single.setBranchId(req.getBranchId());
            single.setDueDate(req.getDueDate());
            single.setTags(req.getTags());
            updated.add(execute(id, single, userEmail));
        }
        return updated;
    }

    private TaskResponse executeInternal(Long expectedParentId, Long taskId, UpdateTaskRequest req, String userEmail) {
        if (req == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Update payload is required");
        }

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
            accessScope.assertCanWriteTasks(actor);
            boolean hasAssigneePatch = Boolean.TRUE.equals(req.getUnassign())
                    || req.getAssignedToId() != null
                    || (req.getAssignedToIds() != null && !req.getAssignedToIds().isEmpty());
            boolean hasOtherEdits = req.getTitle() != null || req.getDescription() != null || req.getNote() != null
                    || req.getPriority() != null || req.getDueDate() != null || req.getStartDate() != null
                    || req.getProgress() != null || req.getEstimatedHours() != null || req.getWeight() != null;
            boolean allowed = accessScope.canReviewTask(actor, task)
                    || (hasAssigneePatch && !hasOtherEdits && accessScope.canDelegateOrCreateSubtask(actor, task));
            if (!allowed) {
                throw accessScope.forbidden("You are not allowed to edit this task");
            }
        } else if (userEmail == null && expectedParentId != null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }

        if (req.getVersion() != null && task.getVersion() != null && !req.getVersion().equals(task.getVersion())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This task was updated by another user. Refresh to continue.");
        }

        String oldTitle = task.getTitle();
        String oldPriority = task.getPriority() != null ? task.getPriority().name() : null;
        LocalDateTime oldDueDate = task.getDueDate();
        Integer oldProgress = task.getProgress();
        Employee oldAssignee = task.getAssignedTo();

        if (req.getTitle() != null) {
            if (req.getTitle().isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Task title cannot be blank");
            }
            task.setTitle(req.getTitle().trim());
        }

        if (req.getDescription() != null) {
            task.setDescription(req.getDescription().trim());
        }

        if (req.getNote() != null) {
            task.setNote(req.getNote().trim());
        }

        if (req.getPriority() != null) {
            task.setPriority(TaskPriority.fromString(req.getPriority()));
        }

        List<Employee> newAssignees = null;
        if (Boolean.TRUE.equals(req.getUnassign())) {
            if (task.getStatus() == TaskStatus.COMPLETED || task.getStatus() == TaskStatus.IN_REVIEW) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Cannot unassign a task that is in review or completed");
            }
            task.setAssignedTo(null);
            task.setStatus(TaskStatus.DRAFT);
            task.setIsDraft(true);
            task.setProgress(0);
            newAssignees = List.of();
        } else if (req.getAssignedToIds() != null && !req.getAssignedToIds().isEmpty()) {
            List<Employee> resolved = new ArrayList<>();
            for (Long aid : req.getAssignedToIds().stream().filter(Objects::nonNull).distinct().toList()) {
                Employee emp = loadAndValidateAssignee(aid, actor, task);
                resolved.add(emp);
            }
            applyPrimaryAssignee(task, resolved.get(0), req);
            newAssignees = resolved;
        } else if (req.getAssignedToId() != null) {
            Employee assignedTo = loadAndValidateAssignee(req.getAssignedToId(), actor, task);
            applyPrimaryAssignee(task, assignedTo, req);
            newAssignees = List.of(assignedTo);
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

        if (task.getDepartment() != null && task.getDepartment().getBranch() != null
                && task.getBranch() != null
                && !task.getDepartment().getBranch().getId().equals(task.getBranch().getId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Department " + task.getDepartment().getName()
                            + " does not belong to branch " + task.getBranch().getName());
        }

        if (req.getStartDate() != null) {
            task.setStartDate(req.getStartDate());
        }

        if (req.getDueDate() != null) {
            task.setDueDate(req.getDueDate());
            task.setEffectiveDueDate(req.getDueDate());
            if (task.getOriginalDueDate() == null) {
                task.setOriginalDueDate(req.getDueDate());
            }
        }

        if (task.getStartDate() != null && task.getDueDate() != null
                && task.getDueDate().isBefore(task.getStartDate())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Due date cannot be earlier than start date");
        }

        boolean scheduleOrAssigneeChanged = req.getAssignedToId() != null
                || (req.getAssignedToIds() != null && !req.getAssignedToIds().isEmpty())
                || req.getStartDate() != null
                || req.getDueDate() != null;
        if (scheduleOrAssigneeChanged) {
            List<Employee> employeesToValidate = newAssignees != null
                    ? newAssignees
                    : (task.getAssignedTo() != null ? List.of(task.getAssignedTo()) : List.of());
            for (Employee emp : employeesToValidate) {
                if (accessScope != null) {
                    accessScope.validateJoiningDate(emp, task.getStartDate(), task.getDueDate());
                }
                if (leaveOverlapValidator != null) {
                    leaveOverlapValidator.assertNoApprovedLeaveOverlap(emp, task.getStartDate(), task.getDueDate());
                }
            }
        }

        if (req.getWeight() != null) {
            if (req.getWeight().doubleValue() <= 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Weight must be positive");
            }
            task.setWeight(req.getWeight());
        }
        if (req.getIsMandatory() != null) {
            task.setIsMandatory(req.getIsMandatory());
        }

        if (req.getEffort() != null) {
            task.setEffort(req.getEffort());
        }

        if (req.getEstimatedHours() != null) {
            if (req.getEstimatedHours() < 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Estimated hours cannot be negative");
            }
            task.setEstimatedHours(req.getEstimatedHours());
        }

        if (req.getActualHours() != null) {
            if (req.getActualHours() < 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Actual hours cannot be negative");
            }
            task.setActualHours(req.getActualHours());
        }

        if (req.getTags() != null) {
            task.setTags(req.getTags());
        }

        if (req.getProgress() != null) {
            if (req.getProgress() < 0 || req.getProgress() > 100) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Progress must be between 0 and 100");
            }
            if (req.getProgress() == 100 && task.getStatus() != TaskStatus.COMPLETED && actor != null
                    && !accessScope.canReviewTask(actor, task)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "Submit work for review rather than setting 100% completion directly");
            }
            task.setProgress(req.getProgress());
            task.setApprovedProgress(req.getProgress());
            if (task.getReportedProgress() == null || task.getReportedProgress() < req.getProgress()) {
                task.setReportedProgress(req.getProgress());
            }
        }

        task.setUpdatedAt(LocalDateTime.now());
        Task saved = taskRepo.save(task);

        if (assignmentSync != null) {
            if (newAssignees != null) {
                assignmentSync.syncMultipleAssignees(saved, newAssignees, actor);
            } else {
                assignmentSync.syncStatusAndProgress(saved);
            }
        }

        if (saved.getParentTask() != null) {
            createTaskUseCase.recalculateParentProgress(saved.getParentTask());
        }

        if (performanceService != null && (scheduleOrAssigneeChanged
                || !Objects.equals(oldProgress, saved.getProgress())
                || req.getWeight() != null
                || req.getEstimatedHours() != null
                || Boolean.TRUE.equals(req.getUnassign()))) {
            if (oldAssignee != null && oldAssignee.getId() != null) {
                performanceService.recalculateForEmployee(oldAssignee.getId());
            }
            performanceService.recalculateForTask(saved);
        }

        recordAuditAndNotifications(saved, actor, oldTitle, oldPriority, oldDueDate, oldProgress, oldAssignee, newAssignees);

        return createTaskUseCase.mapToResponse(saved);
    }

    private Employee loadAndValidateAssignee(Long assigneeId, Employee actor, Task task) {
        Employee assignedTo = employeeRepo.findById(assigneeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Employee not found: " + assigneeId));
        if (Boolean.TRUE.equals(assignedTo.getIsDeleted())
                || Boolean.FALSE.equals(assignedTo.getIsActive())
                || Boolean.TRUE.equals(assignedTo.getIsRetirement())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Selected employee is inactive, retired, or deleted");
        }
        if (actor != null && accessScope != null) {
            accessScope.assertCanAssign(actor, assignedTo, task.getParentTask());
        }
        return assignedTo;
    }

    private void applyPrimaryAssignee(Task task, Employee assignedTo, UpdateTaskRequest req) {
        task.setAssignedTo(assignedTo);
        if (req.getDepartmentId() == null && task.getDepartment() == null && assignedTo.getDepartment() != null) {
            task.setDepartment(assignedTo.getDepartment());
        }
        if (req.getBranchId() == null && task.getBranch() == null) {
            Branch resolvedBranch = assignedTo.getBranch() != null
                    ? assignedTo.getBranch()
                    : (assignedTo.getDepartment() != null ? assignedTo.getDepartment().getBranch() : null);
            task.setBranch(resolvedBranch);
        }
        if (task.getStatus() == TaskStatus.DRAFT || task.getStatus() == TaskStatus.REJECTED) {
            task.setStatus(TaskStatus.PENDING_APPROVAL);
            task.setIsDraft(false);
            if (task.getPublishedAt() == null) {
                task.setPublishedAt(LocalDateTime.now());
            }
        }
    }

    private void recordAuditAndNotifications(Task saved,
                                             Employee actor,
                                             String oldTitle,
                                             String oldPriority,
                                             LocalDateTime oldDueDate,
                                             Integer oldProgress,
                                             Employee oldAssignee,
                                             List<Employee> newAssignees) {
        if (activityService == null) return;
        String newPriority = saved.getPriority() != null ? saved.getPriority().name() : null;
        if (!Objects.equals(oldPriority, newPriority)) {
            activityService.log(saved, actor, "PRIORITY_CHANGED", "priority", oldPriority, newPriority,
                    "Priority changed from " + oldPriority + " to " + newPriority);
        }
        if (!Objects.equals(oldDueDate, saved.getDueDate())) {
            activityService.log(saved, actor, "DUE_DATE_CHANGED", "dueDate",
                    oldDueDate != null ? oldDueDate.toString() : null,
                    saved.getDueDate() != null ? saved.getDueDate().toString() : null,
                    "Due date updated");
        }
        if (!Objects.equals(oldProgress, saved.getProgress())) {
            activityService.log(saved, actor, "PROGRESS_UPDATED", "progress",
                    oldProgress != null ? String.valueOf(oldProgress) : null,
                    saved.getProgress() != null ? String.valueOf(saved.getProgress()) : null,
                    "Progress updated to " + saved.getProgress() + "%");
        }
        if (!Objects.equals(oldTitle, saved.getTitle())) {
            activityService.log(saved, actor, "TASK_UPDATED", "title", oldTitle, saved.getTitle(),
                    "Title updated to \"" + saved.getTitle() + "\"");
        }
        if (newAssignees != null) {
            String oldName = oldAssignee != null ? oldAssignee.getFullName() : null;
            String newNames = newAssignees.isEmpty()
                    ? "Unassigned"
                    : String.join(", ", newAssignees.stream().map(Employee::getFullName).toList());
            String action = oldAssignee == null ? "TASK_ASSIGNED" : "TASK_REASSIGNED";
            activityService.log(saved, actor, action, "assignedTo", oldName, newNames,
                    "Assignment updated to " + newNames);
            if (notificationService != null) {
                for (Employee emp : newAssignees) {
                    if (oldAssignee == null || !emp.getId().equals(oldAssignee.getId())) {
                        notificationService.notify(saved, emp, actor, action,
                                oldAssignee == null ? "Task Assigned" : "Task Reassigned",
                                (actor != null ? actor.getFullName() : "Manager")
                                        + " assigned you task \"" + saved.getTitle() + "\"");
                    }
                }
            }
        }
    }
}
