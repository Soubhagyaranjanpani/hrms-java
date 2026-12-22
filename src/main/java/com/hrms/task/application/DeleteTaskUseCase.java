package com.hrms.task.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.employee.domain.Employee;
import com.hrms.task.domain.Task;
import com.hrms.task.domain.TaskStatus;
import com.hrms.task.domain.TaskSubmission;
import com.hrms.task.dto.BulkDeleteResultResponse;
import com.hrms.task.dto.TaskResponse;
import com.hrms.task.infrastructure.TaskRepository;
import com.hrms.task.infrastructure.TaskSubmissionRepository;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.*;

@Service
public class DeleteTaskUseCase {

    private final TaskRepository taskRepo;
    private final AccessScopeService accessScope;
    private final CreateTaskUseCase createTaskUseCase;
    private final TaskAssignmentSyncService assignmentSync;
    private final TaskActivityService activityService;
    private final TaskSubmissionRepository submissionRepo;
    private final FileStorageService fileStorageService;
    private final EntityManager entityManager;
    private final ObjectMapper objectMapper;
    private final TaskPerformanceService performanceService;

    public DeleteTaskUseCase(TaskRepository taskRepo, AccessScopeService accessScope) {
        this(taskRepo, accessScope, null, null, null, null, null, null, null, null);
    }

    public DeleteTaskUseCase(
            TaskRepository taskRepo,
            AccessScopeService accessScope,
            CreateTaskUseCase createTaskUseCase,
            TaskAssignmentSyncService assignmentSync,
            TaskActivityService activityService) {
        this(taskRepo, accessScope, createTaskUseCase, assignmentSync, activityService, null, null, null, null, null);
    }

    public DeleteTaskUseCase(
            TaskRepository taskRepo,
            AccessScopeService accessScope,
            CreateTaskUseCase createTaskUseCase,
            TaskAssignmentSyncService assignmentSync,
            TaskActivityService activityService,
            TaskSubmissionRepository submissionRepo,
            FileStorageService fileStorageService,
            EntityManager entityManager,
            ObjectMapper objectMapper) {
        this(taskRepo, accessScope, createTaskUseCase, assignmentSync, activityService,
                submissionRepo, fileStorageService, entityManager, objectMapper, null);
    }

    @Autowired
    public DeleteTaskUseCase(
            TaskRepository taskRepo,
            AccessScopeService accessScope,
            CreateTaskUseCase createTaskUseCase,
            TaskAssignmentSyncService assignmentSync,
            TaskActivityService activityService,
            TaskSubmissionRepository submissionRepo,
            FileStorageService fileStorageService,
            EntityManager entityManager,
            ObjectMapper objectMapper,
            TaskPerformanceService performanceService) {
        this.taskRepo = taskRepo;
        this.accessScope = accessScope;
        this.createTaskUseCase = createTaskUseCase;
        this.assignmentSync = assignmentSync;
        this.activityService = activityService;
        this.submissionRepo = submissionRepo;
        this.fileStorageService = fileStorageService;
        this.entityManager = entityManager;
        this.objectMapper = objectMapper;
        this.performanceService = performanceService;
    }

    @Transactional
    public String execute(Long taskId, String userEmail) {
        Employee actor = accessScope.currentUser(userEmail);
        accessScope.assertCanWriteTasks(actor);
        Task task = loadDeletableTask(taskId, actor);
        Set<Long> affectedEmployees = collectAffectedEmployeeIds(task);
        Task parent = task.getParentTask();
        softDeleteRecursively(task, actor, LocalDateTime.now());
        if (parent != null && createTaskUseCase != null) {
            createTaskUseCase.recalculateParentProgress(parent);
        }
        recalculateAffectedPerformance(affectedEmployees);
        return "Task deleted successfully";
    }

    @Transactional
    public int executeBulk(List<Long> taskIds, String userEmail) {
        if (taskIds == null || taskIds.isEmpty()) {
            throw accessScope.badRequest("At least one taskId is required");
        }
        Employee actor = accessScope.currentUser(userEmail);
        accessScope.assertCanWriteTasks(actor);
        List<Long> uniqueIds = taskIds.stream().filter(Objects::nonNull).distinct().toList();
        if (uniqueIds.isEmpty()) {
            throw accessScope.badRequest("At least one valid taskId is required");
        }

        LocalDateTime now = LocalDateTime.now();
        int deletedCount = 0;
        Set<Long> affectedEmployees = new LinkedHashSet<>();
        Set<Long> parentIds = new LinkedHashSet<>();
        for (Long taskId : uniqueIds) {
            Task task = loadDeletableTask(taskId, actor);
            affectedEmployees.addAll(collectAffectedEmployeeIds(task));
            if (task.getParentTask() != null && task.getParentTask().getId() != null) {
                parentIds.add(task.getParentTask().getId());
            }
            softDeleteRecursively(task, actor, now);
            deletedCount++;
        }
        if (createTaskUseCase != null) {
            for (Long pid : parentIds) {
                taskRepo.findById(pid).ifPresent(createTaskUseCase::recalculateParentProgress);
            }
        }
        recalculateAffectedPerformance(affectedEmployees);
        return deletedCount;
    }

    @Transactional
    public BulkDeleteResultResponse executePermanent(Long taskId, String userEmail) {
        if (taskId == null) {
            throw accessScope.badRequest("Task ID is required");
        }
        return executeBulkPermanent(List.of(taskId), userEmail);
    }

    @Transactional
    public BulkDeleteResultResponse executeBulkPermanent(List<Long> taskIds, String userEmail) {
        if (taskIds == null || taskIds.isEmpty()) {
            throw accessScope.badRequest("At least one taskId is required");
        }
        Employee actor = accessScope.currentUser(userEmail);
        accessScope.assertCanWriteTasks(actor);

        List<Long> uniqueIds = taskIds.stream().filter(Objects::nonNull).distinct().toList();
        if (uniqueIds.isEmpty()) {
            throw accessScope.badRequest("At least one valid taskId is required");
        }

        List<Task> roots = new ArrayList<>();
        for (Long id : uniqueIds) {
            Task t = taskRepo.findById(id)
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND, "Task not found with id: " + id));
            if (!accessScope.canReviewTask(actor, t)) {
                throw accessScope.forbidden("You are not allowed to permanently delete task #" + id);
            }
            roots.add(t);
        }

        return permanentlyDeleteRoots(roots, actor, uniqueIds);
    }

    @Transactional
    public BulkDeleteResultResponse emptyTrash(String userEmail) {
        Employee actor = accessScope.currentUser(userEmail);
        if (!accessScope.isAdmin(actor)) {
            throw accessScope.forbidden("Only Admin can permanently empty the task trash");
        }
        List<Task> trashed = taskRepo.findDeletedTasks();
        if (trashed.isEmpty()) {
            return new BulkDeleteResultResponse(true, "Trash is already empty", 0, List.of());
        }
        List<Long> trashedIds = trashed.stream().map(Task::getId).toList();
        return permanentlyDeleteRoots(trashed, actor, trashedIds);
    }

    private BulkDeleteResultResponse permanentlyDeleteRoots(
            List<Task> roots,
            Employee actor,
            List<Long> requestedRootIds) {
        if (entityManager == null) {
            throw new IllegalStateException("EntityManager is required for permanent task deletion");
        }

        // Collect all tasks in the hierarchy (roots + all descendants, whether active or soft-deleted)
        // Ordered top-down (breadth-first) so reversing gives bottom-up deletion order (subtasks before parents).
        List<Task> bfsOrder = new ArrayList<>();
        Set<Long> visitedIds = new LinkedHashSet<>();
        Deque<Task> queue = new ArrayDeque<>();
        for (Task root : roots) {
            if (root != null && root.getId() != null && visitedIds.add(root.getId())) {
                queue.add(root);
                bfsOrder.add(root);
            }
        }
        while (!queue.isEmpty()) {
            Task current = queue.poll();
            List<Task> children = taskRepo.findByParentTask_Id(current.getId());
            for (Task child : children) {
                if (child != null && child.getId() != null && visitedIds.add(child.getId())) {
                    queue.add(child);
                    bfsOrder.add(child);
                }
            }
        }

        List<Long> allTaskIds = new ArrayList<>(visitedIds);
        List<Long> bottomUpIds = new ArrayList<>(allTaskIds);
        Collections.reverse(bottomUpIds);

        Set<Long> survivingParentIds = new LinkedHashSet<>();
        for (Task t : bfsOrder) {
            if (t.getParentTask() != null && t.getParentTask().getId() != null
                    && !visitedIds.contains(t.getParentTask().getId())) {
                survivingParentIds.add(t.getParentTask().getId());
            }
        }

        // Collect proof file paths before deleting task_submissions
        List<String> proofPaths = new ArrayList<>();
        if (submissionRepo != null && !allTaskIds.isEmpty()) {
            for (TaskSubmission s : submissionRepo.findByTaskIdIn(allTaskIds)) {
                if (StringUtils.hasText(s.getProofFilePath())) {
                    proofPaths.add(s.getProofFilePath());
                }
            }
        }

        Set<Long> affectedEmployees = new LinkedHashSet<>();
        for (Task t : bfsOrder) {
            if (t.getAssignedTo() != null && t.getAssignedTo().getId() != null) {
                affectedEmployees.add(t.getAssignedTo().getId());
            }
        }

        // Snapshot audit metadata before physical deletion
        List<Map<String, Object>> deletedMeta = new ArrayList<>();
        for (Task t : bfsOrder) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", t.getId());
            m.put("taskCode", t.getTaskCode());
            m.put("title", t.getTitle());
            m.put("status", t.getStatus() != null ? t.getStatus().name() : null);
            deletedMeta.add(m);
        }

        entityManager.flush();

        Set<String> existingTables = resolveExistingTaskTables();

        // 1. Clear self-FK in task_submissions (ON DELETE NO ACTION)
        if (existingTables.contains("task_submissions")) {
            executeTaskIdUpdate(
                    "UPDATE task_submissions SET parent_submission_id = NULL " +
                    "WHERE task_id IN (:ids) OR parent_submission_id IN (SELECT id FROM task_submissions WHERE task_id IN (:ids))",
                    allTaskIds);
        }

        // 2. Delete task_daily_reviews and task_daily_reports (NO ACTION on subtask_id -> tasks.id)
        if (existingTables.contains("task_daily_reviews") && existingTables.contains("task_daily_reports")) {
            executeTaskIdUpdate(
                    "DELETE FROM task_daily_reviews WHERE daily_report_id IN (SELECT id FROM task_daily_reports WHERE subtask_id IN (:ids))",
                    allTaskIds);
        }
        if (existingTables.contains("task_daily_reports")) {
            executeTaskIdUpdate("DELETE FROM task_daily_reports WHERE subtask_id IN (:ids)", allTaskIds);
        }

        // 3. Delete task_submissions (NO ACTION on task_id and assignment_id)
        if (existingTables.contains("task_submissions")) {
            executeTaskIdUpdate("DELETE FROM task_submissions WHERE task_id IN (:ids)", allTaskIds);
        }

        // 4. Delete attachments, comment mentions, and comments (NO ACTION on task_id)
        if (existingTables.contains("task_attachments")) {
            executeTaskIdUpdate("DELETE FROM task_attachments WHERE task_id IN (:ids)", allTaskIds);
        }
        if (existingTables.contains("task_comment_mentions") && existingTables.contains("task_comments")) {
            executeTaskIdUpdate(
                    "DELETE FROM task_comment_mentions WHERE comment_id IN (SELECT id FROM task_comments WHERE task_id IN (:ids))",
                    allTaskIds);
        }
        if (existingTables.contains("task_comments")) {
            executeTaskIdUpdate("DELETE FROM task_comments WHERE task_id IN (:ids)", allTaskIds);
        }

        // 5. Delete change requests, dependencies, escalations (NO ACTION on task_id)
        if (existingTables.contains("task_change_requests")) {
            executeTaskIdUpdate("DELETE FROM task_change_requests WHERE task_id IN (:ids)", allTaskIds);
        }
        if (existingTables.contains("task_dependencies")) {
            executeTaskIdUpdate("DELETE FROM task_dependencies WHERE task_id IN (:ids) OR depends_on_task_id IN (:ids)", allTaskIds);
        }
        if (existingTables.contains("task_escalations")) {
            executeTaskIdUpdate("DELETE FROM task_escalations WHERE task_id IN (:ids)", allTaskIds);
        }

        // 6. Delete checklists & items, assignments, assignees, notifications, activity logs, tags, time entries, watchers, recurrence, reminders, custom field values
        if (existingTables.contains("task_checklist_items") && existingTables.contains("task_checklists")) {
            executeTaskIdUpdate(
                    "DELETE FROM task_checklist_items WHERE checklist_id IN (SELECT id FROM task_checklists WHERE task_id IN (:ids))",
                    allTaskIds);
        }
        if (existingTables.contains("task_checklists")) {
            executeTaskIdUpdate("DELETE FROM task_checklists WHERE task_id IN (:ids)", allTaskIds);
        }
        if (existingTables.contains("task_assignments")) {
            executeTaskIdUpdate("DELETE FROM task_assignments WHERE task_id IN (:ids)", allTaskIds);
        }
        if (existingTables.contains("task_assignees")) {
            executeTaskIdUpdate("DELETE FROM task_assignees WHERE task_id IN (:ids)", allTaskIds);
        }
        if (existingTables.contains("task_activity_logs")) {
            executeTaskIdUpdate("DELETE FROM task_activity_logs WHERE task_id IN (:ids)", allTaskIds);
        }
        if (existingTables.contains("task_notifications")) {
            executeTaskIdUpdate("DELETE FROM task_notifications WHERE task_id IN (:ids)", allTaskIds);
        }
        if (existingTables.contains("task_custom_field_values")) {
            executeTaskIdUpdate("DELETE FROM task_custom_field_values WHERE task_id IN (:ids)", allTaskIds);
        }
        if (existingTables.contains("task_recurrence_rules")) {
            executeTaskIdUpdate("DELETE FROM task_recurrence_rules WHERE task_id IN (:ids)", allTaskIds);
        }
        if (existingTables.contains("task_reminders")) {
            executeTaskIdUpdate("DELETE FROM task_reminders WHERE task_id IN (:ids)", allTaskIds);
        }
        if (existingTables.contains("task_tag_mappings")) {
            executeTaskIdUpdate("DELETE FROM task_tag_mappings WHERE task_id IN (:ids)", allTaskIds);
        }
        if (existingTables.contains("task_time_entries")) {
            executeTaskIdUpdate("DELETE FROM task_time_entries WHERE task_id IN (:ids)", allTaskIds);
        }
        if (existingTables.contains("task_watchers")) {
            executeTaskIdUpdate("DELETE FROM task_watchers WHERE task_id IN (:ids)", allTaskIds);
        }
        if (existingTables.contains("performance_task_contributions")) {
            executeTaskIdUpdate("DELETE FROM performance_task_contributions WHERE task_id IN (:ids)", allTaskIds);
        }

        // 7. Delete tasks bottom-up (subtasks before parents) so parent_task_id FK (NO ACTION) is always satisfied
        int totalDeletedTasks = 0;
        for (Long id : bottomUpIds) {
            totalDeletedTasks += entityManager.createNativeQuery("DELETE FROM tasks WHERE id = :id")
                    .setParameter("id", id)
                    .executeUpdate();
        }
        entityManager.flush();
        entityManager.clear();

        if (totalDeletedTasks != allTaskIds.size()) {
            throw new IllegalStateException(
                    "Expected to permanently delete " + allTaskIds.size() + " task(s), but deleted " + totalDeletedTasks);
        }

        // 8. Record immutable audit entry in task_outbox_events (survives physical task deletion)
        if (existingTables.contains("task_outbox_events")) {
            recordPermanentDeleteAudit(actor, requestedRootIds, deletedMeta);
        }

        // 9. Recalculate any surviving parent tasks and affected employee performance
        if (createTaskUseCase != null && !survivingParentIds.isEmpty()) {
            for (Long parentId : survivingParentIds) {
                taskRepo.findById(parentId).ifPresent(createTaskUseCase::recalculateParentProgress);
            }
        }
        recalculateAffectedPerformance(affectedEmployees);

        // 10. Clean up physical proof files after transaction commits
        if (fileStorageService != null && !proofPaths.isEmpty()) {
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        proofPaths.forEach(fileStorageService::deleteQuietly);
                    }
                });
            } else {
                proofPaths.forEach(fileStorageService::deleteQuietly);
            }
        }

        String msg = requestedRootIds.size() == 1
                ? "Task permanently deleted from database"
                : requestedRootIds.size() + " tasks permanently deleted from database";
        return new BulkDeleteResultResponse(true, msg, allTaskIds.size(), allTaskIds);
    }

    private void recordPermanentDeleteAudit(
            Employee actor,
            List<Long> rootIds,
            List<Map<String, Object>> deletedMeta) {
        if (entityManager == null) return;
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("actorId", actor.getId());
            payload.put("actorName", actor.getFullName());
            payload.put("deletedAt", LocalDateTime.now().toString());
            payload.put("deletedTasks", deletedMeta);
            String json = objectMapper != null
                    ? objectMapper.writeValueAsString(payload)
                    : payload.toString();

            Timestamp nowTs = Timestamp.valueOf(LocalDateTime.now());
            entityManager.createNativeQuery(
                    "INSERT INTO task_outbox_events (event_id, aggregate_type, aggregate_id, event_type, payload_json, status, retry_count, created_at, published_at) " +
                    "VALUES (:eventId, 'TASK', :aggId, 'TASK_PERMANENTLY_DELETED', :payload, 'PUBLISHED', 0, :createdAt, :publishedAt)")
                    .setParameter("eventId", UUID.randomUUID().toString())
                    .setParameter("aggId", rootIds.isEmpty() ? 0L : rootIds.get(0))
                    .setParameter("payload", json)
                    .setParameter("createdAt", nowTs)
                    .setParameter("publishedAt", nowTs)
                    .executeUpdate();
        } catch (Exception ignored) {
            // Do not abort permanent delete if optional outbox audit serialization fails
        }
    }

    @Transactional
    public TaskResponse restore(Long taskId, String userEmail) {
        Employee actor = accessScope.currentUser(userEmail);
        accessScope.assertCanWriteTasks(actor);
        Task task = taskRepo.findById(taskId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found with id: " + taskId));

        if (!Boolean.TRUE.equals(task.getIsDeleted())) {
            throw accessScope.conflict("Task is already active");
        }
        if (!accessScope.isAdmin(actor) && !accessScope.isSame(actor, task.getAssignedBy())) {
            throw accessScope.forbidden("Only Admin or the task creator can restore deleted tasks");
        }
        if (task.getParentTask() != null && Boolean.TRUE.equals(task.getParentTask().getIsDeleted())) {
            throw accessScope.conflict("Restore the parent task before restoring this subtask");
        }

        task.setIsDeleted(false);
        task.setIsActive(true);
        task.setDeletedAt(null);
        task.setDeletedBy(null);
        task.setUpdatedAt(LocalDateTime.now());
        Task saved = taskRepo.save(task);

        if (saved.getAssignedTo() != null && assignmentSync != null) {
            assignmentSync.syncSingleAssignee(saved, saved.getAssignedTo(), actor);
        }
        if (saved.getParentTask() != null && createTaskUseCase != null) {
            createTaskUseCase.recalculateParentProgress(saved.getParentTask());
        }
        if (saved.getAssignedTo() != null && saved.getAssignedTo().getId() != null) {
            recalculateAffectedPerformance(Set.of(saved.getAssignedTo().getId()));
        }
        if (activityService != null) {
            activityService.log(saved, actor, "TASK_RESTORED", "isDeleted", "true", "false",
                    "Task \"" + saved.getTitle() + "\" restored");
        }
        return createTaskUseCase != null ? createTaskUseCase.mapToResponse(saved) : null;
    }

    @Transactional
    public TaskResponse archive(Long taskId, String userEmail) {
        Employee actor = accessScope.currentUser(userEmail);
        accessScope.assertCanWriteTasks(actor);
        Task task = loadDeletableTask(taskId, actor);
        if (Boolean.TRUE.equals(task.getIsArchived())) {
            throw accessScope.conflict("Task is already archived");
        }
        Set<Long> affectedEmployees = collectAffectedEmployeeIds(task);
        Task parent = task.getParentTask();
        archiveRecursively(task, actor, LocalDateTime.now(), true);
        if (parent != null && createTaskUseCase != null) {
            createTaskUseCase.recalculateParentProgress(parent);
        }
        recalculateAffectedPerformance(affectedEmployees);
        return createTaskUseCase != null ? createTaskUseCase.mapToResponse(task) : null;
    }

    @Transactional
    public TaskResponse unarchive(Long taskId, String userEmail) {
        Employee actor = accessScope.currentUser(userEmail);
        accessScope.assertCanWriteTasks(actor);
        Task task = loadDeletableTask(taskId, actor);
        if (!Boolean.TRUE.equals(task.getIsArchived())) {
            throw accessScope.conflict("Task is not archived");
        }
        archiveRecursively(task, actor, LocalDateTime.now(), false);
        if (task.getParentTask() != null && createTaskUseCase != null) {
            createTaskUseCase.recalculateParentProgress(task.getParentTask());
        }
        recalculateAffectedPerformance(collectAffectedEmployeeIds(task));
        return createTaskUseCase != null ? createTaskUseCase.mapToResponse(task) : null;
    }

    private void archiveRecursively(Task task, Employee actor, LocalDateTime now, boolean archive) {
        task.setIsArchived(archive);
        task.setIsActive(!archive);
        task.setArchivedAt(archive ? now : null);
        task.setUpdatedAt(now);
        Task saved = taskRepo.save(task);
        if (assignmentSync != null) {
            if (archive) {
                assignmentSync.deactivateAll(saved.getId());
            } else if (saved.getAssignedTo() != null) {
                assignmentSync.syncSingleAssignee(saved, saved.getAssignedTo(), actor);
            }
        }
        if (activityService != null) {
            activityService.log(saved, actor,
                    archive ? "TASK_ARCHIVED" : "TASK_UNARCHIVED",
                    "isArchived",
                    String.valueOf(!archive),
                    String.valueOf(archive),
                    "Task \"" + saved.getTitle() + "\" " + (archive ? "archived" : "unarchived"));
        }
        List<Task> subtasks = taskRepo.findByParentTaskAndIsDeletedFalse(saved);
        if (subtasks != null) {
            for (Task sub : subtasks) {
                archiveRecursively(sub, actor, now, archive);
            }
        }
    }

    private Set<Long> collectAffectedEmployeeIds(Task task) {
        Set<Long> ids = new LinkedHashSet<>();
        if (task == null) return ids;
        if (task.getAssignedTo() != null && task.getAssignedTo().getId() != null) {
            ids.add(task.getAssignedTo().getId());
        }
        List<Task> subtasks = taskRepo.findByParentTaskAndIsDeletedFalse(task);
        if (subtasks != null) {
            for (Task sub : subtasks) {
                ids.addAll(collectAffectedEmployeeIds(sub));
            }
        }
        return ids;
    }

    private void recalculateAffectedPerformance(Set<Long> employeeIds) {
        if (performanceService == null || employeeIds == null || employeeIds.isEmpty()) return;
        for (Long empId : employeeIds) {
            performanceService.recalculateForEmployee(empId);
        }
    }

    @Transactional
    public TaskResponse duplicate(Long taskId, String userEmail) {
        Employee actor = accessScope.currentUser(userEmail);
        accessScope.assertCanWriteTasks(actor);
        Task source = taskRepo.findById(taskId)
                .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found with id: " + taskId));

        if (!accessScope.canReviewTask(actor, source)) {
            throw accessScope.forbidden("You are not allowed to duplicate this task");
        }

        LocalDateTime now = LocalDateTime.now();
        Task copy = new Task();
        copy.setTitle(source.getTitle() + " (Copy)");
        copy.setDescription(source.getDescription());
        copy.setNote(source.getNote());
        copy.setPriority(source.getPriority());
        copy.setStatus(TaskStatus.DRAFT);
        copy.setIsDraft(true);
        copy.setProgress(0);
        copy.setAssignedBy(actor);
        copy.setDepartment(source.getDepartment());
        copy.setBranch(source.getBranch());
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

        Task saved = createTaskUseCase != null ? createTaskUseCase.persistWithCode(copy) : taskRepo.save(copy);
        if (activityService != null) {
            activityService.log(saved, actor, "TASK_CREATED", "status", null, "DRAFT",
                    "Duplicated from task #" + source.getId());
        }
        return createTaskUseCase != null ? createTaskUseCase.mapToResponse(saved) : null;
    }

    private Task loadDeletableTask(Long taskId, Employee actor) {
        Task task = taskRepo.findById(taskId)
                .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Task not found with id: " + taskId));

        if (!accessScope.canReviewTask(actor, task)) {
            throw accessScope.forbidden("You are not allowed to delete this task");
        }
        return task;
    }

    private void softDeleteRecursively(Task task, Employee actor, LocalDateTime now) {
        task.setIsDeleted(true);
        task.setIsActive(false);
        task.setDeletedAt(now);
        task.setDeletedBy(actor);
        task.setUpdatedAt(now);
        taskRepo.save(task);

        if (assignmentSync != null) {
            assignmentSync.deactivateAll(task.getId());
        }
        if (activityService != null) {
            activityService.log(task, actor, "TASK_DELETED", "isDeleted", "false", "true",
                    "Task \"" + task.getTitle() + "\" moved to trash");
        }

        List<Task> subtasks = taskRepo.findByParentTaskAndIsDeletedFalse(task);
        for (Task subtask : subtasks) {
            softDeleteRecursively(subtask, actor, now);
        }
    }

    private void executeTaskIdUpdate(String sql, List<Long> taskIds) {
        jakarta.persistence.Query q = entityManager.createNativeQuery(sql);
        if (q != null) {
            q.setParameter("ids", taskIds).executeUpdate();
        }
    }

    private Set<String> resolveExistingTaskTables() {
        jakarta.persistence.Query probe = entityManager.createNativeQuery(
                "SELECT table_name FROM information_schema.tables " +
                "WHERE table_schema = current_schema() AND (table_name LIKE 'task%' OR table_name = 'performance_task_contributions')");
        if (probe == null) {
            return Set.of(
                    "task_submissions", "task_attachments", "task_comments", "task_change_requests",
                    "task_dependencies", "task_escalations", "task_checklists", "task_checklist_items",
                    "task_assignments", "task_activity_logs", "task_notifications"
            );
        }
        @SuppressWarnings("unchecked")
        List<Object> rows = probe.getResultList();
        Set<String> names = new HashSet<>();
        if (rows != null) {
            for (Object row : rows) {
                if (row != null) names.add(String.valueOf(row).toLowerCase(Locale.ROOT));
            }
        }
        return names;
    }
}
