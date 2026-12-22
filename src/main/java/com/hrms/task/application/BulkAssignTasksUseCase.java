package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.master.domain.Branch;
import com.hrms.master.domain.Department;
import com.hrms.task.domain.Task;
import com.hrms.task.domain.TaskStatus;
import com.hrms.task.dto.BulkTaskAssignRequest;
import com.hrms.task.dto.BulkTaskResponse;
import com.hrms.task.dto.TaskResponse;
import com.hrms.task.infrastructure.TaskRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.*;

@Service
public class BulkAssignTasksUseCase {

    private final TaskRepository taskRepo;
    private final AccessScopeService accessScope;
    private final CreateTaskUseCase createTaskUseCase;
    private final TaskLeaveOverlapValidator leaveOverlapValidator;
    private final TaskAssignmentSyncService assignmentSync;
    private final TaskActivityService activityService;
    private final TaskNotificationService notificationService;
    private final TaskPerformanceService performanceService;

    public BulkAssignTasksUseCase(
            TaskRepository taskRepo,
            AccessScopeService accessScope,
            CreateTaskUseCase createTaskUseCase,
            TaskLeaveOverlapValidator leaveOverlapValidator) {
        this(taskRepo, accessScope, createTaskUseCase, leaveOverlapValidator, null, null, null, null);
    }

    public BulkAssignTasksUseCase(
            TaskRepository taskRepo,
            AccessScopeService accessScope,
            CreateTaskUseCase createTaskUseCase,
            TaskLeaveOverlapValidator leaveOverlapValidator,
            TaskAssignmentSyncService assignmentSync,
            TaskActivityService activityService,
            TaskNotificationService notificationService) {
        this(taskRepo, accessScope, createTaskUseCase, leaveOverlapValidator,
                assignmentSync, activityService, notificationService, null);
    }

    @Autowired
    public BulkAssignTasksUseCase(
            TaskRepository taskRepo,
            AccessScopeService accessScope,
            CreateTaskUseCase createTaskUseCase,
            TaskLeaveOverlapValidator leaveOverlapValidator,
            TaskAssignmentSyncService assignmentSync,
            TaskActivityService activityService,
            TaskNotificationService notificationService,
            TaskPerformanceService performanceService) {
        this.taskRepo = taskRepo;
        this.accessScope = accessScope;
        this.createTaskUseCase = createTaskUseCase;
        this.leaveOverlapValidator = leaveOverlapValidator;
        this.assignmentSync = assignmentSync;
        this.activityService = activityService;
        this.notificationService = notificationService;
        this.performanceService = performanceService;
    }

    @Transactional
    public BulkTaskResponse execute(BulkTaskAssignRequest req, String userEmail) {
        if (req == null) {
            throw accessScope.badRequest("Assignment request is required");
        }

        Employee actor = accessScope.currentUser(userEmail);
        accessScope.assertCanWriteTasks(actor);

        boolean skipOnLeaveOverlap = Boolean.TRUE.equals(req.getSkipOnLeaveOverlap());
        String mode = StringUtils.hasText(req.getAssignmentMode())
                ? req.getAssignmentMode().trim().toUpperCase(Locale.ROOT)
                : ((req.getAssignments() != null && !req.getAssignments().isEmpty()) ? "INDIVIDUAL" : "ALL_TO_ALL");

        if ("INDIVIDUAL".equals(mode)) {
            return executeIndividualMappings(req, actor, skipOnLeaveOverlap);
        }

        return executeBatchMatrix(req, actor, mode, skipOnLeaveOverlap);
    }

    private BulkTaskResponse executeIndividualMappings(BulkTaskAssignRequest req,
                                                     Employee actor,
                                                     boolean skipOnLeaveOverlap) {
        if (req.getAssignments() == null || req.getAssignments().isEmpty()) {
            throw accessScope.badRequest("At least one task-to-assignee mapping is required for INDIVIDUAL mode");
        }

        Map<Long, Employee> employeeCache = new HashMap<>();
        List<Task> tasksToSave = new ArrayList<>();
        List<List<Employee>> syncTeams = new ArrayList<>();
        List<BulkTaskResponse.BulkTaskFailure> skipped = new ArrayList<>();
        int totalRequested = 0;

        for (BulkTaskAssignRequest.TaskAssignmentMapping mapping : req.getAssignments()) {
            if (mapping == null || mapping.getTaskId() == null) {
                throw accessScope.badRequest("Each assignment mapping must specify taskId");
            }
            List<Long> targetIds = mapping.getAssigneeIds() == null ? List.of() :
                    mapping.getAssigneeIds().stream().filter(Objects::nonNull).distinct().toList();
            if (targetIds.isEmpty()) {
                throw accessScope.badRequest("At least one assigneeId is required for task ID: " + mapping.getTaskId());
            }

            Task task = loadAssignableTask(mapping.getTaskId(), actor);
            List<Employee> assignees = targetIds.stream()
                    .map(id -> {
                        Employee emp = employeeCache.get(id);
                        if (emp == null) {
                            emp = accessScope.resolveAssignableEmployee(id, actor, task.getParentTask());
                            employeeCache.put(id, emp);
                        } else {
                            accessScope.assertCanAssign(actor, emp, task.getParentTask());
                        }
                        return emp;
                    })
                    .toList();

            boolean sharedTask = Boolean.TRUE.equals(mapping.getSharedTask()) || assignees.size() == 1;

            if (sharedTask) {
                List<Employee> eligible = new ArrayList<>();
                for (Employee emp : assignees) {
                    totalRequested++;
                    accessScope.validateJoiningDate(emp, task.getStartDate(), task.getDueDate());
                    if (leaveOverlapValidator != null && leaveOverlapValidator.shouldSkipForLeaveOverlap(
                            emp, task.getTitle(), task.getStartDate(), task.getDueDate(),
                            skipOnLeaveOverlap, skipped)) {
                        continue;
                    }
                    eligible.add(emp);
                }
                if (eligible.isEmpty()) continue;

                applyAssignmentToTask(task, eligible.get(0), actor);
                tasksToSave.add(task);
                syncTeams.add(eligible);
            } else {
                boolean reusedOriginal = false;
                for (Employee emp : assignees) {
                    totalRequested++;
                    accessScope.validateJoiningDate(emp, task.getStartDate(), task.getDueDate());
                    if (leaveOverlapValidator != null && leaveOverlapValidator.shouldSkipForLeaveOverlap(
                            emp, task.getTitle(), task.getStartDate(), task.getDueDate(),
                            skipOnLeaveOverlap, skipped)) {
                        continue;
                    }
                    if ((task.getAssignedTo() == null || task.getStatus() == TaskStatus.DRAFT) && !reusedOriginal) {
                        applyAssignmentToTask(task, emp, actor);
                        tasksToSave.add(task);
                        syncTeams.add(List.of(emp));
                        reusedOriginal = true;
                    } else {
                        Task copy = cloneTaskForAssignee(task, emp, actor);
                        tasksToSave.add(copy);
                        syncTeams.add(List.of(emp));
                    }
                }
            }
        }

        return persistAndBuildResponse(tasksToSave, syncTeams, skipped, totalRequested, actor);
    }

    private BulkTaskResponse executeBatchMatrix(BulkTaskAssignRequest req,
                                              Employee actor,
                                              String mode,
                                              boolean skipOnLeaveOverlap) {
        if (req.getTaskIds() == null || req.getTaskIds().isEmpty()) {
            throw accessScope.badRequest("At least one taskId is required");
        }
        if (req.getAssigneeIds() == null || req.getAssigneeIds().isEmpty()) {
            throw accessScope.badRequest("At least one assigneeId is required");
        }

        List<Long> taskIds = req.getTaskIds().stream().filter(Objects::nonNull).distinct().toList();
        List<Long> assigneeIds = req.getAssigneeIds().stream().filter(Objects::nonNull).distinct().toList();

        if (taskIds.isEmpty()) throw accessScope.badRequest("At least one valid taskId is required");
        if (assigneeIds.isEmpty()) throw accessScope.badRequest("At least one valid assigneeId is required");

        List<Task> sourceTasks = taskIds.stream()
                .map(taskId -> loadAssignableTask(taskId, actor))
                .toList();

        Map<Long, Employee> empCache = new HashMap<>();
        List<Task> tasksToSave = new ArrayList<>();
        List<List<Employee>> syncTeams = new ArrayList<>();
        List<BulkTaskResponse.BulkTaskFailure> skipped = new ArrayList<>();
        int totalRequested = 0;

        for (Task source : sourceTasks) {
            List<Employee> assignees = assigneeIds.stream()
                    .map(id -> {
                        Employee emp = empCache.get(id);
                        if (emp == null) {
                            emp = accessScope.resolveAssignableEmployee(id, actor, source.getParentTask());
                            empCache.put(id, emp);
                        } else {
                            accessScope.assertCanAssign(actor, emp, source.getParentTask());
                        }
                        return emp;
                    })
                    .toList();

            if ("SHARED".equals(mode)) {
                List<Employee> eligible = new ArrayList<>();
                for (Employee assignee : assignees) {
                    totalRequested++;
                    accessScope.validateJoiningDate(assignee, source.getStartDate(), source.getDueDate());
                    if (leaveOverlapValidator != null && leaveOverlapValidator.shouldSkipForLeaveOverlap(
                            assignee, source.getTitle(), source.getStartDate(), source.getDueDate(),
                            skipOnLeaveOverlap, skipped)) {
                        continue;
                    }
                    eligible.add(assignee);
                }
                if (eligible.isEmpty()) continue;
                applyAssignmentToTask(source, eligible.get(0), actor);
                tasksToSave.add(source);
                syncTeams.add(eligible);
                continue;
            }

            boolean reusedDraft = false;
            for (Employee assignee : assignees) {
                totalRequested++;
                accessScope.validateJoiningDate(assignee, source.getStartDate(), source.getDueDate());
                if (leaveOverlapValidator != null && leaveOverlapValidator.shouldSkipForLeaveOverlap(
                        assignee, source.getTitle(), source.getStartDate(), source.getDueDate(),
                        skipOnLeaveOverlap, skipped)) {
                    continue;
                }

                if (source.getAssignedTo() == null && !reusedDraft) {
                    applyAssignmentToTask(source, assignee, actor);
                    tasksToSave.add(source);
                    syncTeams.add(List.of(assignee));
                    reusedDraft = true;
                } else if (accessScope.isSame(source.getAssignedTo(), assignee)) {
                    applyAssignmentToTask(source, assignee, actor);
                    tasksToSave.add(source);
                    syncTeams.add(List.of(assignee));
                } else {
                    Task copy = cloneTaskForAssignee(source, assignee, actor);
                    tasksToSave.add(copy);
                    syncTeams.add(List.of(assignee));
                }
            }
        }

        return persistAndBuildResponse(tasksToSave, syncTeams, skipped, totalRequested, actor);
    }

    private Task loadAssignableTask(Long taskId, Employee actor) {
        Task source = taskRepo.findById(taskId)
                .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Task not found with ID: " + taskId));

        if (!accessScope.canDelegateOrCreateSubtask(actor, source)) {
            throw accessScope.forbidden("You are not allowed to assign task: " + source.getTitle());
        }
        if (source.getStatus() == TaskStatus.COMPLETED) {
            throw accessScope.conflict("Completed task cannot be reassigned: " + source.getTitle());
        }
        return source;
    }

    private void applyAssignmentToTask(Task task, Employee primaryAssignee, Employee actor) {
        LocalDateTime now = LocalDateTime.now();
        Department dept = primaryAssignee.getDepartment() != null
                ? primaryAssignee.getDepartment()
                : task.getDepartment();
        Branch branch = primaryAssignee.getBranch() != null
                ? primaryAssignee.getBranch()
                : (dept != null && dept.getBranch() != null ? dept.getBranch() : task.getBranch());

        task.setAssignedTo(primaryAssignee);
        task.setAssignedBy(actor);
        task.setDepartment(dept);
        task.setBranch(branch);
        if (task.getStatus() == null || task.getStatus() == TaskStatus.DRAFT || task.getStatus() == TaskStatus.REJECTED) {
            task.setStatus(TaskStatus.PENDING_APPROVAL);
            task.setProgress(0);
            task.setApprovedProgress(0);
            task.setReportedProgress(0);
            task.setAcceptedAt(null);
        }
        task.setIsDraft(false);
        if (task.getPublishedAt() == null) {
            task.setPublishedAt(now);
        }
        task.setUpdatedAt(now);
    }

    private Task cloneTaskForAssignee(Task source, Employee assignee, Employee actor) {
        LocalDateTime now = LocalDateTime.now();
        Department dept = assignee.getDepartment() != null ? assignee.getDepartment() : source.getDepartment();
        Branch branch = assignee.getBranch() != null
                ? assignee.getBranch()
                : (dept != null && dept.getBranch() != null ? dept.getBranch() : source.getBranch());

        Task copy = new Task();
        copy.setTitle(source.getTitle());
        copy.setDescription(source.getDescription());
        copy.setNote(source.getNote());
        copy.setPriority(source.getPriority());
        copy.setStatus(TaskStatus.PENDING_APPROVAL);
        copy.setIsDraft(false);
        copy.setPublishedAt(now);
        copy.setProgress(0);
        copy.setApprovedProgress(0);
        copy.setReportedProgress(0);
        copy.setWeight(source.getWeight() != null ? source.getWeight() : java.math.BigDecimal.ONE);
        copy.setIsMandatory(source.getIsMandatory() == null || source.getIsMandatory());
        copy.setAssignedTo(assignee);
        copy.setAssignedBy(actor);
        copy.setDepartment(dept);
        copy.setBranch(branch);
        copy.setParentTask(source.getParentTask());
        copy.setDepth(source.getDepth() != null ? source.getDepth() : 0);
        copy.setStartDate(source.getStartDate());
        copy.setDueDate(source.getDueDate());
        copy.setEstimatedHours(source.getEstimatedHours());
        copy.setEffort(source.getEffort());
        copy.setTags(source.getTags());
        copy.setIsActive(true);
        copy.setIsDeleted(false);
        copy.setIsArchived(false);
        copy.setVersion(0L);
        copy.setCreatedAt(now);
        copy.setUpdatedAt(now);
        return copy;
    }

    private BulkTaskResponse persistAndBuildResponse(List<Task> tasksToSave,
                                                     List<List<Employee>> syncTeams,
                                                     List<BulkTaskResponse.BulkTaskFailure> skipped,
                                                     int totalRequested,
                                                     Employee actor) {
        List<Task> savedTasks = taskRepo.saveAll(tasksToSave);
        boolean codeUpdated = false;
        for (Task t : savedTasks) {
            if (t.getId() != null && !StringUtils.hasText(t.getTaskCode())) {
                t.setTaskCode(String.format("TSK-%04d", t.getId()));
                codeUpdated = true;
            }
        }
        if (codeUpdated) {
            savedTasks = taskRepo.saveAll(savedTasks);
        }

        for (int i = 0; i < savedTasks.size(); i++) {
            Task saved = savedTasks.get(i);
            List<Employee> team = syncTeams.get(i);
            if (assignmentSync != null) {
                assignmentSync.syncMultipleAssignees(saved, team, actor);
            }
            if (activityService != null) {
                String names = String.join(", ", team.stream().map(Employee::getFullName).toList());
                activityService.log(saved, actor, "TASK_ASSIGNED", "assignedTo", null, names,
                        "Assigned task \"" + saved.getTitle() + "\" to " + names);
            }
            if (notificationService != null) {
                for (Employee emp : team) {
                    notificationService.notify(saved, emp, actor, "TASK_ASSIGNED",
                            "Task Assigned",
                            actor.getFullName() + " assigned you task \"" + saved.getTitle() + "\"");
                }
            }
            if (performanceService != null) {
                performanceService.recalculateForTask(saved);
            }
        }

        List<TaskResponse> savedResponses = createTaskUseCase.mapToResponseBatch(savedTasks);

        return new BulkTaskResponse(
                totalRequested,
                savedResponses.size(),
                skipped.size(),
                savedResponses,
                skipped
        );
    }
}
