package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.master.domain.Branch;
import com.hrms.master.domain.Department;
import com.hrms.master.infrastructure.BranchRepository;
import com.hrms.master.infrastructure.DepartmentRepository;
import com.hrms.task.domain.*;
import com.hrms.task.dto.TaskAssigneeDto;
import com.hrms.task.dto.TaskCreateRequest;
import com.hrms.task.dto.TaskResponse;
import com.hrms.task.infrastructure.TaskAssignmentRepository;
import com.hrms.task.infrastructure.TaskCommentRepository;
import com.hrms.task.infrastructure.TaskRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.*;

@Service
public class CreateTaskUseCase {

    public static final int MAX_SUBTASK_DEPTH = 5;

    private final TaskRepository taskRepo;
    private final EmployeeRepository employeeRepo;
    private final DepartmentRepository departmentRepo;
    private final BranchRepository branchRepo;
    private final AccessScopeService accessScope;
    private final TaskLeaveOverlapValidator leaveOverlapValidator;
    private final TaskAssignmentRepository assignmentRepo;
    private final TaskAssignmentSyncService assignmentSync;
    private final TaskActivityService activityService;
    private final TaskNotificationService notificationService;
    private final TaskCommentRepository commentRepo;
    private final TaskPerformanceService performanceService;

    @Autowired(required = false)
    private TaskDeadlineCalculationService deadlineCalculationService;

    public CreateTaskUseCase(
            TaskRepository taskRepo,
            EmployeeRepository employeeRepo,
            DepartmentRepository departmentRepo,
            BranchRepository branchRepo,
            AccessScopeService accessScope,
            TaskLeaveOverlapValidator leaveOverlapValidator) {
        this(taskRepo, employeeRepo, departmentRepo, branchRepo, accessScope, leaveOverlapValidator,
                null, null, null, null, null, null);
    }

    public CreateTaskUseCase(
            TaskRepository taskRepo,
            EmployeeRepository employeeRepo,
            DepartmentRepository departmentRepo,
            BranchRepository branchRepo,
            AccessScopeService accessScope,
            TaskLeaveOverlapValidator leaveOverlapValidator,
            TaskAssignmentRepository assignmentRepo,
            TaskAssignmentSyncService assignmentSync,
            TaskActivityService activityService,
            TaskNotificationService notificationService,
            TaskCommentRepository commentRepo) {
        this(taskRepo, employeeRepo, departmentRepo, branchRepo, accessScope, leaveOverlapValidator,
                assignmentRepo, assignmentSync, activityService, notificationService, commentRepo, null);
    }

    @Autowired
    public CreateTaskUseCase(
            TaskRepository taskRepo,
            EmployeeRepository employeeRepo,
            DepartmentRepository departmentRepo,
            BranchRepository branchRepo,
            AccessScopeService accessScope,
            TaskLeaveOverlapValidator leaveOverlapValidator,
            TaskAssignmentRepository assignmentRepo,
            TaskAssignmentSyncService assignmentSync,
            TaskActivityService activityService,
            TaskNotificationService notificationService,
            TaskCommentRepository commentRepo,
            TaskPerformanceService performanceService) {
        this.taskRepo = taskRepo;
        this.employeeRepo = employeeRepo;
        this.departmentRepo = departmentRepo;
        this.branchRepo = branchRepo;
        this.accessScope = accessScope;
        this.leaveOverlapValidator = leaveOverlapValidator;
        this.assignmentRepo = assignmentRepo;
        this.assignmentSync = assignmentSync;
        this.activityService = activityService;
        this.notificationService = notificationService;
        this.commentRepo = commentRepo;
        this.performanceService = performanceService;
    }

    @Transactional
    public TaskResponse execute(TaskCreateRequest req, String userEmail) {
        Employee assignedBy = employeeRepo.findByEmail(userEmail)
                .orElseThrow(() -> accessScope.forbidden("User not found with email: " + userEmail));

        accessScope.assertCanWriteTasks(assignedBy);

        boolean isDraft = req != null && "DRAFT".equalsIgnoreCase(req.getStatus());
        validateBasicFields(req, isDraft);

        List<Long> requestedAssigneeIds = collectAssigneeIds(req);

        if (requestedAssigneeIds.isEmpty()) {
            if (!isDraft) {
                throw accessScope.badRequest("Assignee is required");
            }
            Department dept = resolveDepartment(req.getDepartmentId(), assignedBy, false, true);
            Branch branch = resolveBranch(req.getBranchId(), dept, assignedBy, true);
            Task parent = resolveParentTask(req.getParentTaskId(), branch, assignedBy);
            Task draft = buildTaskEntity(req, null, assignedBy, dept, branch, parent, TaskStatus.DRAFT);
            Task saved = persistWithCode(draft);
            logAndSyncAfterCreate(saved, List.of(), assignedBy);
            return mapToResponse(saved);
        }

        Task preResolvedParent = req.getParentTaskId() != null
                ? resolveParentTask(req.getParentTaskId(), null, assignedBy)
                : null;

        List<Employee> assignees = requestedAssigneeIds.stream()
                .map(id -> accessScope.resolveAssignableEmployee(id, assignedBy, preResolvedParent))
                .toList();

        Employee primary = assignees.get(0);
        Department dept = resolveDepartment(req.getDepartmentId(), primary, false, false);
        Branch branch = resolveBranch(req.getBranchId(), dept, primary, false);

        if (dept.getBranch() != null && !dept.getBranch().getId().equals(branch.getId())) {
            throw accessScope.badRequest("Department " + dept.getName() +
                    " does not belong to branch " + branch.getName());
        }

        if (assignees.size() == 1 && primary.getDepartment() != null
                && !primary.getDepartment().getId().equals(dept.getId())) {
            throw accessScope.badRequest("Selected employee does not belong to department " + dept.getName());
        }

        boolean applyExt = Boolean.TRUE.equals(req.getApplySuggestedExtension());
        boolean hasKeepReason = StringUtils.hasText(req.getKeepOriginalDeadlineReason());
        com.hrms.task.dto.LeaveOverlapCheckResponse primaryOverlapEval = null;

        for (Employee emp : assignees) {
            accessScope.validateJoiningDate(emp, req.getStartDate(), req.getDueDate());
            if (leaveOverlapValidator != null) {
                if (!applyExt && !hasKeepReason) {
                    leaveOverlapValidator.assertNoApprovedLeaveOverlap(emp, req.getStartDate(), req.getDueDate());
                } else if (deadlineCalculationService != null && emp.getId().equals(primary.getId()) && req.getDueDate() != null) {
                    java.time.LocalDate startD = req.getStartDate() != null ? req.getStartDate().toLocalDate() : req.getDueDate().toLocalDate();
                    java.time.LocalDate endD = req.getDueDate().toLocalDate();
                    primaryOverlapEval = deadlineCalculationService.evaluateLeaveOverlap(emp, startD, endD, null);
                }
            }
        }

        TaskStatus initialStatus = resolveInitialStatus(req.getStatus(), primary);
        Task parent = resolveParentTask(req.getParentTaskId(), branch, assignedBy);
        Task task = buildTaskEntity(req, primary, assignedBy, dept, branch, parent, initialStatus);
        LocalDateTime requestedDueDate = req.getDueDate();
        if (applyExt && primaryOverlapEval != null && primaryOverlapEval.isHasOverlap() && primaryOverlapEval.getSuggestedDueDateTime() != null) {
            LocalDateTime sugDue = req.getSuggestedDueDate() != null ? req.getSuggestedDueDate() : primaryOverlapEval.getSuggestedDueDateTime();
            task.setOriginalDueDate(requestedDueDate);
            task.setEffectiveDueDate(sugDue);
            task.setDueDate(sugDue);
            task.setPlannedWorkingHours(primaryOverlapEval.getPlannedWorkingHours());
            task.setLeaveExtensionHours(primaryOverlapEval.getLeaveOverlapHours());
            task.setExtensionReason(primaryOverlapEval.getSummaryMessage());
            task.setExtendedBy(assignedBy);
            task.setExtendedAt(LocalDateTime.now());
        } else if (task.getDueDate() != null) {
            task.setOriginalDueDate(task.getDueDate());
            task.setEffectiveDueDate(task.getDueDate());
            if (deadlineCalculationService != null && req.getStartDate() != null) {
                int wDays = deadlineCalculationService.calculateWorkingDays(primary, req.getStartDate().toLocalDate(), task.getDueDate().toLocalDate());
                double dailyH = deadlineCalculationService.resolveDailyShiftHours(null);
                task.setPlannedWorkingHours(Math.round(wDays * dailyH * 100.0) / 100.0);
            }
        }
        Task savedTask = persistWithCode(task);

        logAndSyncAfterCreate(savedTask, assignees, assignedBy);
        if (deadlineCalculationService != null && primaryOverlapEval != null && primaryOverlapEval.isHasOverlap()) {
            deadlineCalculationService.recordAssignmentExtensionDecision(
                    savedTask,
                    primary,
                    requestedDueDate,
                    savedTask.getEffectiveDueDate() != null ? savedTask.getEffectiveDueDate() : savedTask.getDueDate(),
                    primaryOverlapEval.getPlannedWorkingHours(),
                    primaryOverlapEval.getLeaveOverlapHours(),
                    primaryOverlapEval.getApprovedLeaveDays(),
                    applyExt,
                    applyExt ? primaryOverlapEval.getSummaryMessage() : req.getKeepOriginalDeadlineReason().trim(),
                    assignedBy);
        }
        if (parent != null) {
            recalculateParentProgress(parent);
        }
        return mapToResponse(savedTask);
    }

    private List<Long> collectAssigneeIds(TaskCreateRequest req) {
        if (req == null) return List.of();
        List<Long> ids = new ArrayList<>();
        if (req.getAssignedToId() != null) ids.add(req.getAssignedToId());
        if (req.getAssignedToIds() != null) {
            req.getAssignedToIds().stream().filter(Objects::nonNull).forEach(ids::add);
        }
        return ids.stream().distinct().toList();
    }

    Task persistWithCode(Task task) {
        Task saved = taskRepo.save(task);
        if (saved.getId() != null && !StringUtils.hasText(saved.getTaskCode())) {
            saved.setTaskCode(String.format("TSK-%04d", saved.getId()));
            saved = taskRepo.save(saved);
        }
        return saved;
    }

    void logAndSyncAfterCreate(Task saved, List<Employee> assignees, Employee actor) {
        if (assignmentSync != null && !assignees.isEmpty()) {
            assignmentSync.syncMultipleAssignees(saved, assignees, actor);
        }
        if (activityService != null) {
            String actionType = saved.getParentTask() != null ? "SUBTASK_CREATED" : "TASK_CREATED";
            String desc = (saved.getParentTask() != null ? "Subtask created: " : "Task created: ") + saved.getTitle();
            activityService.log(saved, actor, actionType, "status", null,
                    saved.getStatus() != null ? saved.getStatus().name() : null, desc);
        }
        if (notificationService != null && saved.getStatus() != TaskStatus.DRAFT) {
            for (Employee emp : assignees) {
                notificationService.notify(saved, emp, actor, "TASK_ASSIGNED",
                        "New Task Assigned",
                        actor.getFullName() + " assigned you task \"" + saved.getTitle() + "\"");
            }
        }
    }

    public void recalculateParentProgress(Task parent) {
        recalculateParentProgress(parent, new HashSet<>());
    }

    private void recalculateParentProgress(Task parent, Set<Long> visitedParentIds) {
        if (parent == null || parent.getId() == null || !visitedParentIds.add(parent.getId())) return;
        List<Task> activeSubtasks = taskRepo.findByParentTaskAndIsDeletedFalse(parent);
        if (activeSubtasks == null) activeSubtasks = List.of();
        List<Task> eligible = activeSubtasks.stream()
                .filter(s -> !Boolean.TRUE.equals(s.getIsArchived()))
                .filter(s -> s.getStatus() != TaskStatus.CANCELLED && s.getStatus() != TaskStatus.REJECTED)
                .toList();

        if (!eligible.isEmpty()) {
            boolean hasCustomWeights = eligible.stream()
                    .anyMatch(s -> s.getWeight() != null && s.getWeight().doubleValue() > 0.0
                            && s.getWeight().compareTo(java.math.BigDecimal.ONE) != 0);
            boolean allHaveEstHours = eligible.stream()
                    .allMatch(s -> s.getEstimatedHours() != null && s.getEstimatedHours() > 0);

            double totalWeight = 0.0;
            double weightedApproved = 0.0;
            double weightedReported = 0.0;

            for (Task sub : eligible) {
                double w = hasCustomWeights
                        ? (sub.getWeight() != null && sub.getWeight().doubleValue() > 0 ? sub.getWeight().doubleValue() : 1.0)
                        : (allHaveEstHours ? sub.getEstimatedHours().doubleValue() : 1.0);
                int subApproved = sub.getStatus() == TaskStatus.COMPLETED ? 100
                        : (sub.getApprovedProgress() != null ? sub.getApprovedProgress()
                        : (sub.getProgress() != null ? sub.getProgress() : 0));
                int subReported = sub.getStatus() == TaskStatus.COMPLETED ? 100
                        : (sub.getReportedProgress() != null ? sub.getReportedProgress() : subApproved);
                totalWeight += w;
                weightedApproved += w * subApproved;
                weightedReported += w * subReported;
            }

            int appPct = totalWeight > 0 ? Math.max(0, Math.min(100, (int) Math.round(weightedApproved / totalWeight))) : 0;
            int repPct = totalWeight > 0 ? Math.max(0, Math.min(100, (int) Math.round(weightedReported / totalWeight))) : 0;
            parent.setApprovedProgress(appPct);
            parent.setProgress(appPct);
            parent.setReportedProgress(Math.max(appPct, repPct));
            parent.setUpdatedAt(LocalDateTime.now());
            Task savedParent = taskRepo.save(parent);
            if (assignmentSync != null) {
                assignmentSync.syncStatusAndProgress(savedParent);
            }
            if (performanceService != null) {
                performanceService.recalculateForTask(savedParent);
            }
            if (savedParent.getParentTask() != null) {
                recalculateParentProgress(savedParent.getParentTask(), visitedParentIds);
            }
        } else if (parent.getStatus() != TaskStatus.COMPLETED) {
            parent.setApprovedProgress(0);
            parent.setProgress(0);
            parent.setReportedProgress(0);
            parent.setUpdatedAt(LocalDateTime.now());
            Task savedParent = taskRepo.save(parent);
            if (assignmentSync != null) {
                assignmentSync.syncStatusAndProgress(savedParent);
            }
            if (performanceService != null) {
                performanceService.recalculateForTask(savedParent);
            }
            if (savedParent.getParentTask() != null) {
                recalculateParentProgress(savedParent.getParentTask(), visitedParentIds);
            }
        }
    }

    void validateBasicFields(TaskCreateRequest req, boolean allowEmptyDueDate) {
        if (req == null) {
            throw accessScope.badRequest("Task payload is required");
        }
        if (!StringUtils.hasText(req.getTitle())) {
            throw accessScope.badRequest("Task title is required");
        }
        if (!allowEmptyDueDate && req.getDueDate() == null) {
            throw accessScope.badRequest("Task due date is required");
        }
        if (req.getStartDate() != null && req.getDueDate() != null
                && req.getDueDate().isBefore(req.getStartDate())) {
            throw accessScope.badRequest("Due date cannot be earlier than start date");
        }
        if (req.getEstimatedHours() != null && req.getEstimatedHours() < 0) {
            throw accessScope.badRequest("Estimated hours cannot be negative");
        }
    }

    Department resolveDepartment(Long requestedDepartmentId,
                                 Employee assignee,
                                 boolean preferAssigneeDepartment,
                                 boolean allowNull) {
        if (preferAssigneeDepartment && assignee != null && assignee.getDepartment() != null) {
            return assignee.getDepartment();
        }
        if (requestedDepartmentId != null) {
            return departmentRepo.findById(requestedDepartmentId)
                    .orElseThrow(() -> accessScope.badRequest("Department not found with ID: " + requestedDepartmentId));
        }
        if (assignee != null && assignee.getDepartment() != null) {
            return assignee.getDepartment();
        }
        if (allowNull) {
            return null;
        }
        throw accessScope.badRequest("Department is required");
    }

    Branch resolveBranch(Long requestedBranchId, Department dept, Employee assignee, boolean allowNull) {
        if (requestedBranchId != null) {
            return branchRepo.findById(requestedBranchId)
                    .orElseThrow(() -> accessScope.badRequest("Branch not found with ID: " + requestedBranchId));
        }
        if (dept != null && dept.getBranch() != null) {
            return dept.getBranch();
        }
        if (assignee != null && assignee.getBranch() != null) {
            return assignee.getBranch();
        }
        if (allowNull) {
            return null;
        }
        throw accessScope.badRequest("Branch is required");
    }

    Task resolveParentTask(Long parentTaskId, Branch branch, Employee assignedBy) {
        if (parentTaskId == null) {
            return null;
        }
        Task parent = taskRepo.findById(parentTaskId)
                .orElseThrow(() -> accessScope.badRequest("Parent task not found with ID: " + parentTaskId));

        if (Boolean.TRUE.equals(parent.getIsDeleted())) {
            throw accessScope.badRequest("Cannot create subtask under a deleted parent task");
        }
        int parentDepth = parent.getDepth() != null ? parent.getDepth() : computeDepth(parent);
        if (parentDepth + 1 > MAX_SUBTASK_DEPTH) {
            throw accessScope.badRequest("Maximum subtask nesting depth (" + MAX_SUBTASK_DEPTH + " levels) exceeded");
        }
        if (parent.getBranch() != null && branch != null && !parent.getBranch().getId().equals(branch.getId())) {
            throw accessScope.badRequest("Subtask must belong to the same branch as parent task");
        }
        if (!accessScope.canDelegateOrCreateSubtask(assignedBy, parent)) {
            throw accessScope.forbidden("You cannot create subtasks under this task");
        }
        return parent;
    }

    private int computeDepth(Task task) {
        int depth = 0;
        Set<Long> visited = new HashSet<>();
        Task cursor = task;
        while (cursor != null && cursor.getParentTask() != null) {
            if (cursor.getId() != null && !visited.add(cursor.getId())) {
                break;
            }
            depth++;
            cursor = cursor.getParentTask();
            if (depth > MAX_SUBTASK_DEPTH + 1) break;
        }
        return depth;
    }

    TaskStatus resolveInitialStatus(String requestedStatus, Employee assignee) {
        if (assignee == null || "DRAFT".equalsIgnoreCase(requestedStatus)) {
            return TaskStatus.DRAFT;
        }
        return TaskStatus.PENDING_APPROVAL;
    }

    Task buildTaskEntity(TaskCreateRequest req,
                         Employee assignedTo,
                         Employee assignedBy,
                         Department dept,
                         Branch branch,
                         Task parent,
                         TaskStatus initialStatus) {
        LocalDateTime now = LocalDateTime.now();
        Task task = new Task();
        task.setTitle(req.getTitle().trim());
        task.setDescription(req.getDescription());
        task.setNote(req.getNote());
        task.setPriority(TaskPriority.fromString(req.getPriority()));
        task.setStatus(initialStatus);
        task.setIsDraft(initialStatus == TaskStatus.DRAFT);
        task.setPublishedAt(initialStatus == TaskStatus.DRAFT ? null : now);
        task.setProgress(0);
        task.setReportedProgress(0);
        task.setApprovedProgress(0);
        task.setWeight(req.getWeight() != null && req.getWeight().doubleValue() > 0
                ? req.getWeight() : java.math.BigDecimal.ONE);
        task.setIsMandatory(req.getIsMandatory() == null || req.getIsMandatory());
        task.setReopenedCount(0);
        task.setCompletedLate(false);
        task.setAssignedTo(assignedTo);
        task.setAssignedBy(assignedBy);
        task.setDepartment(dept);
        task.setBranch(branch);
        task.setStartDate(req.getStartDate());
        task.setDueDate(req.getDueDate());
        task.setOriginalDueDate(req.getDueDate());
        task.setEffectiveDueDate(req.getDueDate());
        task.setEstimatedHours(req.getEstimatedHours());
        task.setEffort(req.getEffort());
        task.setTags(req.getTags());
        task.setParentTask(parent);
        task.setDepth(parent != null ? ((parent.getDepth() != null ? parent.getDepth() : computeDepth(parent)) + 1) : 0);
        task.setIsActive(true);
        task.setIsDeleted(false);
        task.setIsArchived(false);
        task.setVersion(0L);
        task.setCreatedAt(now);
        task.setUpdatedAt(now);
        return task;
    }

    public List<TaskResponse> mapToResponseBatch(List<Task> tasks) {
        if (tasks == null || tasks.isEmpty()) return List.of();
        List<Long> ids = tasks.stream().map(Task::getId).filter(Objects::nonNull).toList();

        Map<Long, long[]> subtaskCounts = new HashMap<>();
        if (!ids.isEmpty()) {
            for (Object[] row : taskRepo.countSubtasksByParentIds(ids)) {
                Long parentId = ((Number) row[0]).longValue();
                long total = row[1] != null ? ((Number) row[1]).longValue() : 0L;
                long done = row[2] != null ? ((Number) row[2]).longValue() : 0L;
                subtaskCounts.put(parentId, new long[]{total, done});
            }
        }

        Map<Long, Integer> commentCounts = new HashMap<>();
        if (commentRepo != null && !ids.isEmpty()) {
            for (Object[] row : commentRepo.countActiveByTaskIds(ids)) {
                Long taskId = ((Number) row[0]).longValue();
                int count = row[1] != null ? ((Number) row[1]).intValue() : 0;
                commentCounts.put(taskId, count);
            }
        }

        Map<Long, List<TaskAssigneeDto>> assigneesMap = new HashMap<>();
        if (assignmentRepo != null && !ids.isEmpty()) {
            for (TaskAssignment a : assignmentRepo.findByTask_IdInAndIsActiveTrue(ids)) {
                if (a.getTask() == null || a.getAssignee() == null) continue;
                assigneesMap.computeIfAbsent(a.getTask().getId(), k -> new ArrayList<>())
                        .add(toAssigneeDto(a));
            }
        }

        List<TaskResponse> responses = tasks.stream()
                .map(t -> mapToResponse(t, subtaskCounts, commentCounts, assigneesMap, false))
                .toList();

        if (leaveOverlapValidator != null) {
            Map<Long, TaskResponse> byId = new LinkedHashMap<>();
            for (TaskResponse r : responses) {
                if (r.getId() != null) byId.put(r.getId(), r);
            }
            leaveOverlapValidator.populateOverlapMetadataBatch(tasks, byId);
        }
        return responses;
    }

    public TaskResponse mapToResponse(Task t) {
        return mapToResponse(t, null, null, null, true);
    }

    private TaskResponse mapToResponse(Task t,
                                       Map<Long, long[]> subtaskCounts,
                                       Map<Long, Integer> commentCounts,
                                       Map<Long, List<TaskAssigneeDto>> assigneesMap,
                                       boolean populateOverlapIndividually) {
        TaskResponse r = new TaskResponse();

        r.setId(t.getId());
        r.setTaskCode(StringUtils.hasText(t.getTaskCode())
                ? t.getTaskCode()
                : (t.getId() != null ? String.format("TSK-%04d", t.getId()) : null));
        r.setTitle(t.getTitle());
        r.setDescription(t.getDescription());
        r.setNote(t.getNote());

        if (t.getStatus() != null) {
            r.setStatus(String.valueOf(t.getStatus()));
            r.setLifecycleState(t.getStatus().getLifecycleState());
        }
        if (t.getPriority() != null) r.setPriority(String.valueOf(t.getPriority()));

        int appProg = t.getApprovedProgress() != null ? t.getApprovedProgress() : (t.getProgress() != null ? t.getProgress() : 0);
        int repProg = t.getReportedProgress() != null ? t.getReportedProgress() : appProg;
        r.setProgress(appProg);
        r.setApprovedProgress(appProg);
        r.setReportedProgress(repProg);
        r.setWeight(t.getWeight() != null ? t.getWeight() : java.math.BigDecimal.ONE);
        r.setIsMandatory(t.getIsMandatory() == null || t.getIsMandatory());
        r.setCompletedLate(Boolean.TRUE.equals(t.getCompletedLate()));
        r.setReopenedCount(t.getReopenedCount() != null ? t.getReopenedCount() : 0);
        r.setLastReopenedAt(t.getLastReopenedAt());
        r.setCancelledAt(t.getCancelledAt());
        r.setCancelReason(t.getCancelReason());
        r.setEffort(t.getEffort());
        r.setTags(t.getTags());
        r.setDepth(t.getDepth() != null ? t.getDepth() : 0);
        r.setVersion(t.getVersion() != null ? t.getVersion() : 0L);
        r.setIsDraft(Boolean.TRUE.equals(t.getIsDraft()) || t.getStatus() == TaskStatus.DRAFT);
        r.setIsDeleted(Boolean.TRUE.equals(t.getIsDeleted()));
        r.setOverdue(isOverdue(t));

        if (t.getAssignedTo() != null) {
            r.setAssignedTo(t.getAssignedTo().getFullName());
            r.setAssignedToId(t.getAssignedTo().getId());
        }

        if (t.getAssignedBy() != null) {
            String fullName = t.getAssignedBy().getFullName();
            r.setAssignedBy(fullName);
            r.setAssignedById(t.getAssignedBy().getId());
            r.setCreatedByName(fullName);
        }

        if (t.getDepartment() != null) {
            r.setDepartment(t.getDepartment().getName());
            r.setDepartmentId(t.getDepartment().getId());
        }

        if (t.getBranch() != null) {
            r.setBranchId(t.getBranch().getId());
            r.setBranchName(t.getBranch().getName());
        }

        LocalDateTime effectiveDue = t.getEffectiveDueDate() != null ? t.getEffectiveDueDate() : t.getDueDate();
        r.setDueDate(effectiveDue);
        r.setOriginalDueDate(t.getOriginalDueDate() != null ? t.getOriginalDueDate() : effectiveDue);
        r.setEffectiveDueDate(effectiveDue);
        r.setPlannedWorkingHours(t.getPlannedWorkingHours());
        r.setLeaveExtensionHours(t.getLeaveExtensionHours());
        r.setExtensionReason(t.getExtensionReason());
        r.setExtendedAt(t.getExtendedAt());
        boolean isExt = (t.getLeaveExtensionHours() != null && t.getLeaveExtensionHours() > 0)
                || (t.getOriginalDueDate() != null && effectiveDue != null && effectiveDue.isAfter(t.getOriginalDueDate()));
        r.setDeadlineExtended(isExt);
        r.setStartDate(t.getStartDate());
        r.setAcceptedAt(t.getAcceptedAt());
        r.setSubmittedAt(t.getSubmittedAt());
        r.setCompletedAt(t.getCompletedAt());
        r.setCreatedAt(t.getCreatedAt());
        r.setUpdatedAt(t.getUpdatedAt());

        r.setEstimatedHours(t.getEstimatedHours());
        r.setActualHours(t.getActualHours());

        if (t.getParentTask() != null) {
            r.setParentTaskId(t.getParentTask().getId());
            r.setParentTaskTitle(t.getParentTask().getTitle());
        }

        if (subtaskCounts != null) {
            r.setSubtasks(List.of());
            if (t.getId() != null && subtaskCounts.containsKey(t.getId())) {
                long[] counts = subtaskCounts.get(t.getId());
                r.setSubtaskCount((int) counts[0]);
                r.setCompletedSubtaskCount((int) counts[1]);
            } else {
                r.setSubtaskCount(0);
                r.setCompletedSubtaskCount(0);
            }
        } else if (t.getSubtasks() != null && !t.getSubtasks().isEmpty()) {
            List<TaskResponse> activeSubs = t.getSubtasks().stream()
                    .filter(sub -> sub != null && !Boolean.TRUE.equals(sub.getIsDeleted()))
                    .map(sub -> mapToResponse(sub, null, null, null, false))
                    .toList();
            r.setSubtasks(activeSubs);
            r.setSubtaskCount(activeSubs.size());
            r.setCompletedSubtaskCount((int) activeSubs.stream()
                    .filter(s -> "COMPLETED".equals(s.getStatus()))
                    .count());
        } else {
            r.setSubtasks(List.of());
            r.setSubtaskCount(0);
            r.setCompletedSubtaskCount(0);
        }

        if (commentCounts != null && t.getId() != null) {
            r.setCommentCount(commentCounts.getOrDefault(t.getId(), 0));
        }

        if (assigneesMap != null && t.getId() != null && assigneesMap.containsKey(t.getId())) {
            r.setAssignees(assigneesMap.get(t.getId()));
        } else if (assignmentRepo != null && t.getId() != null && assigneesMap == null) {
            List<TaskAssigneeDto> list = assignmentRepo
                    .findByTask_IdAndIsActiveTrueOrderByIsPrimaryDescAssignedAtAsc(t.getId())
                    .stream()
                    .map(this::toAssigneeDto)
                    .toList();
            r.setAssignees(list);
        } else if (t.getAssignedTo() != null) {
            Employee e = t.getAssignedTo();
            r.setAssignees(List.of(new TaskAssigneeDto(
                    e.getId(), e.getEmployeeCode(), e.getFullName(), e.getEmail(),
                    e.getRole() != null ? e.getRole().getName() : null,
                    e.getDepartment() != null ? e.getDepartment().getName() : null,
                    true,
                    t.getStatus() != null ? t.getStatus().name() : null,
                    t.getProgress(),
                    t.getCreatedAt(),
                    t.getAcceptedAt()
            )));
        } else {
            r.setAssignees(List.of());
        }

        if (populateOverlapIndividually && leaveOverlapValidator != null) {
            leaveOverlapValidator.populateOverlapMetadata(t, r);
        }

        return r;
    }

    private TaskAssigneeDto toAssigneeDto(TaskAssignment a) {
        Employee e = a.getAssignee();
        int app = a.getApprovedProgress() != null ? a.getApprovedProgress()
                : (a.getProgressPercent() != null ? a.getProgressPercent() : 0);
        int rep = a.getReportedProgress() != null ? a.getReportedProgress() : app;
        TaskAssigneeDto dto = new TaskAssigneeDto(
                e.getId(),
                e.getEmployeeCode(),
                e.getFullName(),
                e.getEmail(),
                e.getRole() != null ? e.getRole().getName() : null,
                e.getDepartment() != null ? e.getDepartment().getName() : null,
                Boolean.TRUE.equals(a.getIsPrimary()),
                a.getAssignmentStatus(),
                app,
                a.getAssignedAt(),
                a.getAcceptedAt()
        );
        dto.setApprovedProgress(app);
        dto.setReportedProgress(rep);
        dto.setAllocationWeight(a.getAllocationWeight() != null
                ? a.getAllocationWeight() : new java.math.BigDecimal("100.00"));
        return dto;
    }

    private boolean isOverdue(Task t) {
        LocalDateTime due = t.getEffectiveDueDate() != null ? t.getEffectiveDueDate() : t.getDueDate();
        if (due == null || t.getStatus() == null) return false;
        if (t.getStatus().isClosedOrNonActionable()) {
            return false;
        }
        return due.isBefore(LocalDateTime.now());
    }
}
