package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.task.domain.*;
import com.hrms.task.dto.TaskActivityResponse;
import com.hrms.task.dto.TaskDashboardOverviewResponse;
import com.hrms.task.dto.TaskDashboardSummaryResponse;
import com.hrms.task.dto.TaskResponse;
import com.hrms.task.dto.TaskWorkloadItemResponse;
import com.hrms.task.infrastructure.TaskActivityLogRepository;
import com.hrms.task.infrastructure.TaskAssignmentRepository;
import com.hrms.task.infrastructure.TaskNotificationRepository;
import com.hrms.task.infrastructure.TaskRepository;
import com.hrms.task.infrastructure.TaskSubmissionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
public class TaskDashboardService {

    private final TaskRepository taskRepo;
    private final AccessScopeService scope;
    private final CreateTaskUseCase createTaskUseCase;
    private final TaskAssignmentRepository assignmentRepo;
    private final TaskActivityLogRepository activityRepo;
    private final TaskNotificationRepository notificationRepo;
    private final TaskSubmissionRepository submissionRepo;

    @Transactional(readOnly = true)
    public TaskDashboardOverviewResponse getOverview(
            String email, Long branchId, Long departmentId, Long managerId,
            boolean onlyMine, int activityLimit, int upcomingDays) {
        Employee viewer = scope.currentUser(email);
        List<Task> scopedAll = loadAuthorizedActiveTasks(viewer, branchId, departmentId, managerId, onlyMine);

        TaskDashboardOverviewResponse res = new TaskDashboardOverviewResponse();
        res.setSummary(buildSummaryFromTasks(viewer, scopedAll));
        res.setWorkload(buildWorkloadFromTasks(viewer, scopedAll, onlyMine));
        res.setRecentActivity(getRecentActivity(email, activityLimit, onlyMine));
        res.setUpcomingDeadlines(buildUpcomingFromTasks(scopedAll, upcomingDays));
        return res;
    }

    @Transactional(readOnly = true)
    public TaskDashboardSummaryResponse getSummary(
            String email, Long branchId, Long departmentId, Long managerId) {
        return getSummary(email, branchId, departmentId, managerId, false);
    }

    @Transactional(readOnly = true)
    public TaskDashboardSummaryResponse getSummary(
            String email, Long branchId, Long departmentId, Long managerId, boolean onlyMine) {
        Employee viewer = scope.currentUser(email);
        List<Task> scopedAll = loadAuthorizedActiveTasks(viewer, branchId, departmentId, managerId, onlyMine);
        return buildSummaryFromTasks(viewer, scopedAll);
    }

    TaskDashboardSummaryResponse buildSummaryFromTasks(Employee viewer, List<Task> scopedAll) {

        List<Task> parents = scopedAll.stream()
                .filter(t -> t.getParentTask() == null)
                .toList();
        List<Task> subtasks = scopedAll.stream()
                .filter(t -> t.getParentTask() != null)
                .toList();

        LocalDateTime now = LocalDateTime.now();
        long totalParents = parents.size();
        long pending = 0;
        long inProgress = 0;
        long completed = 0;
        long overdue = 0;
        long pendingReview = 0;
        long draft = 0;
        long changeReq = 0;
        long rejected = 0;
        long cancelled = 0;

        for (Task t : parents) {
            TaskStatus st = t.getStatus();
            if (st == null) continue;
            switch (st) {
                case DRAFT -> draft++;
                case PENDING_APPROVAL -> pending++;
                case IN_PROGRESS -> inProgress++;
                case IN_REVIEW -> pendingReview++;
                case CHANGE_REQUESTED -> {
                    changeReq++;
                    pendingReview++;
                }
                case COMPLETED -> completed++;
                case REJECTED -> rejected++;
                case CANCELLED -> cancelled++;
            }
            if (t.getDueDate() != null
                    && t.getDueDate().isBefore(now)
                    && !st.isClosedOrNonActionable()) {
                overdue++;
            }
        }

        // Completion Rate = completed eligible parent tasks / total eligible parent tasks (excluding drafts, cancelled & rejected)
        long eligibleParents = parents.stream()
                .filter(t -> t.getStatus() != null && !t.getStatus().isTerminalExcludedFromEligibility())
                .count();
        int completionRate = eligibleParents > 0
                ? (int) Math.round((completed * 100.0) / eligibleParents)
                : 0;

        Map<String, Long> breakdown = new LinkedHashMap<>();
        breakdown.put("DRAFT", draft);
        breakdown.put("PENDING_APPROVAL", pending);
        breakdown.put("IN_PROGRESS", inProgress);
        breakdown.put("IN_REVIEW", parents.stream().filter(t -> t.getStatus() == TaskStatus.IN_REVIEW).count());
        breakdown.put("CHANGE_REQUESTED", changeReq);
        breakdown.put("COMPLETED", completed);
        breakdown.put("REJECTED", rejected);
        breakdown.put("CANCELLED", cancelled);

        TaskDashboardSummaryResponse res = new TaskDashboardSummaryResponse();
        res.setTotalTasks(totalParents);
        res.setPendingTasks(pending);
        res.setInProgressTasks(inProgress);
        res.setCompletedTasks(completed);
        res.setOverdueTasks(overdue);
        res.setPendingReviewTasks(pendingReview);
        res.setSubtasksCount(subtasks.size());
        res.setCompletionRate(completionRate);
        res.setCompletionPercentage(completionRate);
        res.setDraftTasks(draft);
        res.setChangeRequestedTasks(changeReq);
        res.setRejectedTasks(rejected);
        res.setStatusBreakdown(breakdown);
        res.setUnreadNotifications(notificationRepo.countByRecipientIdAndIsReadFalse(viewer.getId()));

        List<Long> scopedIds = scopedAll.stream().map(Task::getId).filter(Objects::nonNull).toList();
        if (!scopedIds.isEmpty()) {
            Object[] reportAgg = submissionRepo.countReportMetricsByTaskIds(scopedIds);
            if (reportAgg != null && reportAgg.length == 1 && reportAgg[0] instanceof Object[] nested) {
                reportAgg = nested;
            }
            if (reportAgg != null && reportAgg.length >= 2) {
                res.setDailyReports(reportAgg[0] != null ? ((Number) reportAgg[0]).longValue() : 0L);
                res.setPendingDailyReports(reportAgg[1] != null ? ((Number) reportAgg[1]).longValue() : 0L);
            }
        }
        return res;
    }

    @Transactional(readOnly = true)
    public List<TaskWorkloadItemResponse> getWorkload(
            String email, Long branchId, Long departmentId) {
        return getWorkload(email, branchId, departmentId, false);
    }

    @Transactional(readOnly = true)
    public List<TaskWorkloadItemResponse> getWorkload(
            String email, Long branchId, Long departmentId, boolean onlyMine) {
        Employee viewer = scope.currentUser(email);
        List<Task> tasks = loadAuthorizedActiveTasks(viewer, branchId, departmentId, null, onlyMine);
        return buildWorkloadFromTasks(viewer, tasks, onlyMine);
    }

    List<TaskWorkloadItemResponse> buildWorkloadFromTasks(Employee viewer, List<Task> tasks, boolean onlyMine) {

        Map<Long, List<Task>> byEmployee = new LinkedHashMap<>();
        Map<Long, Employee> empMeta = new HashMap<>();

        for (Task t : tasks) {
            if (t.getAssignedTo() == null || t.getAssignedTo().getId() == null) continue;
            Employee emp = t.getAssignedTo();
            if (onlyMine && !scope.isSame(viewer, emp)) {
                continue;
            }
            if (scope.roleOf(viewer) == RoleType.MANAGER
                    && !scope.isSame(viewer, emp)
                    && !scope.isManagerOf(viewer, emp)) {
                continue;
            }
            if (scope.roleOf(viewer) == RoleType.EMPLOYEE && !scope.isSame(viewer, emp)) {
                continue;
            }
            empMeta.putIfAbsent(emp.getId(), emp);
            byEmployee.computeIfAbsent(emp.getId(), k -> new ArrayList<>()).add(t);
        }

        LocalDateTime now = LocalDateTime.now();
        return byEmployee.entrySet().stream()
                .map(entry -> {
                    Employee emp = empMeta.get(entry.getKey());
                    List<Task> list = entry.getValue();
                    long total = list.size();
                    long active = list.stream().filter(t ->
                            t.getStatus() == TaskStatus.PENDING_APPROVAL
                                    || t.getStatus() == TaskStatus.IN_PROGRESS
                                    || t.getStatus() == TaskStatus.IN_REVIEW
                                    || t.getStatus() == TaskStatus.CHANGE_REQUESTED).count();
                    long pendingAcc = list.stream().filter(t -> t.getStatus() == TaskStatus.PENDING_APPROVAL).count();
                    long inReview = list.stream().filter(t -> t.getStatus() == TaskStatus.IN_REVIEW).count();
                    long overdue = list.stream().filter(t -> t.getDueDate() != null
                            && t.getDueDate().isBefore(now)
                            && t.getStatus() != null
                            && !t.getStatus().isClosedOrNonActionable()).count();
                    long completed = list.stream().filter(t -> t.getStatus() == TaskStatus.COMPLETED).count();
                    long est = list.stream().mapToLong(t -> t.getEstimatedHours() != null ? t.getEstimatedHours() : 0L).sum();
                    long act = list.stream().mapToLong(t -> t.getActualHours() != null ? t.getActualHours() : 0L).sum();

                    return new TaskWorkloadItemResponse(
                            emp.getId(),
                            emp.getEmployeeCode(),
                            emp.getFullName(),
                            scope.roleOf(emp).name(),
                            emp.getDepartment() != null ? emp.getDepartment().getName() : "—",
                            total,
                            active,
                            pendingAcc,
                            inReview,
                            overdue,
                            completed,
                            est,
                            act
                    );
                })
                .sorted(Comparator.comparingLong(TaskWorkloadItemResponse::getActiveCount).reversed()
                        .thenComparing(TaskWorkloadItemResponse::getEmployeeName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TaskActivityResponse> getRecentActivity(String email, int limit) {
        return getRecentActivity(email, limit, false);
    }

    @Transactional(readOnly = true)
    public List<TaskActivityResponse> getRecentActivity(String email, int limit, boolean onlyMine) {
        Employee viewer = scope.currentUser(email);
        int safeLimit = Math.min(50, Math.max(1, limit));

        RoleType role = scope.roleOf(viewer);
        boolean orgWide = scope.isPrivileged(viewer) && !onlyMine;

        Map<Long, Task> tasksById = new HashMap<>();
        List<TaskActivityLog> logs;

        if (orgWide) {
            logs = activityRepo.findAllByOrderByCreatedAtDescIdDesc(PageRequest.of(0, safeLimit));
            Set<Long> taskIds = logs.stream()
                    .map(TaskActivityLog::getTaskId)
                    .filter(Objects::nonNull)
                    .collect(java.util.stream.Collectors.toSet());
            if (!taskIds.isEmpty()) {
                taskRepo.findAllById(taskIds).forEach(t -> tasksById.put(t.getId(), t));
            }
        } else {
            Set<Long> sharedTaskIds = new HashSet<>(assignmentRepo.findActiveTaskIdsByAssigneeId(viewer.getId()));
            List<Long> directReportIds = (role == RoleType.MANAGER && !onlyMine)
                    ? scope.directReports(viewer).stream().map(Employee::getId).toList()
                    : List.of();
            if (role == RoleType.MANAGER && !onlyMine && !directReportIds.isEmpty()) {
                sharedTaskIds.addAll(assignmentRepo.findActiveTaskIdsByAssigneeIds(directReportIds));
            }

            // Fetch only the recent activity window and hydrate its referenced tasks (never taskRepo.findAll())
            List<TaskActivityLog> candidateLogs = activityRepo.findAllByOrderByCreatedAtDescIdDesc(PageRequest.of(0, 120));
            Set<Long> candidateTaskIds = candidateLogs.stream()
                    .map(TaskActivityLog::getTaskId)
                    .filter(Objects::nonNull)
                    .collect(java.util.stream.Collectors.toSet());
            if (!candidateTaskIds.isEmpty()) {
                taskRepo.findAllWithAssociationsByIdIn(candidateTaskIds).stream()
                        .filter(t -> {
                            if (onlyMine || role == RoleType.EMPLOYEE) {
                                return scope.isAssignedToTask(viewer, t)
                                        || sharedTaskIds.contains(t.getId())
                                        || (Boolean.TRUE.equals(t.getIsDeleted()) && scope.isSame(viewer, t.getDeletedBy()));
                            }
                            return scope.canViewTask(viewer, t)
                                    || sharedTaskIds.contains(t.getId())
                                    || (Boolean.TRUE.equals(t.getIsDeleted()) && scope.isSame(viewer, t.getDeletedBy()));
                        })
                        .forEach(t -> tasksById.put(t.getId(), t));
            }
            if (tasksById.isEmpty()) return List.of();
            logs = candidateLogs.stream()
                    .filter(l -> l.getTaskId() != null && tasksById.containsKey(l.getTaskId()))
                    .limit(safeLimit)
                    .toList();
        }

        return logs.stream()
                .filter(l -> orgWide || tasksById.containsKey(l.getTaskId()))
                .map(l -> {
                    Task t = tasksById.get(l.getTaskId());
                    TaskActivityResponse dto = new TaskActivityResponse();
                    dto.setId(l.getId());
                    dto.setTaskId(l.getTaskId());
                    if (t != null) {
                        dto.setTaskCode(t.getTaskCode() != null ? t.getTaskCode() : String.format("TSK-%04d", t.getId()));
                        dto.setTaskTitle(t.getTitle());
                        dto.setTaskDeleted(Boolean.TRUE.equals(t.getIsDeleted()));
                    } else if (l.getTaskId() != null) {
                        dto.setTaskCode(String.format("TSK-%04d", l.getTaskId()));
                        dto.setTaskDeleted(true);
                    }
                    dto.setActorId(l.getActorId());
                    dto.setActorName(l.getActorName());
                    dto.setAction(l.getAction());
                    dto.setActionType(l.getActionType() != null ? l.getActionType() : l.getAction());
                    dto.setFieldName(l.getFieldName());
                    dto.setOldValue(l.getOldValue());
                    dto.setNewValue(l.getNewValue());
                    dto.setDescription(l.getDescription());
                    dto.setCreatedAt(l.getCreatedAt());
                    return dto;
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TaskResponse> getUpcomingDeadlines(String email, int days) {
        return getUpcomingDeadlines(email, days, false);
    }

    @Transactional(readOnly = true)
    public List<TaskResponse> getUpcomingDeadlines(String email, int days, boolean onlyMine) {
        Employee viewer = scope.currentUser(email);
        List<Task> scopedAll = loadAuthorizedActiveTasks(viewer, null, null, null, onlyMine);
        return buildUpcomingFromTasks(scopedAll, days);
    }

    private List<TaskResponse> buildUpcomingFromTasks(List<Task> scopedAll, int days) {
        int safeDays = Math.min(60, Math.max(1, days));
        LocalDateTime cutoff = LocalDateTime.now().plusDays(safeDays);

        List<Task> upcoming = scopedAll.stream()
                .filter(t -> t.getDueDate() != null)
                .filter(t -> t.getStatus() != null && !t.getStatus().isClosedOrNonActionable())
                .filter(t -> !t.getDueDate().isAfter(cutoff))
                .sorted(Comparator.comparing(Task::getDueDate))
                .limit(20)
                .toList();

        return createTaskUseCase.mapToResponseBatch(upcoming);
    }

    List<Task> loadAuthorizedActiveTasks(
            Employee viewer, Long branchId, Long departmentId, Long managerId) {
        return loadAuthorizedActiveTasks(viewer, branchId, departmentId, managerId, false);
    }

    List<Task> loadAuthorizedActiveTasks(
            Employee viewer, Long branchId, Long departmentId, Long managerId, boolean onlyMine) {
        RoleType role = scope.roleOf(viewer);
        Set<Long> sharedTaskIds = (role == RoleType.ADMIN || role == RoleType.HR) && !onlyMine
                ? Set.of()
                : new HashSet<>(assignmentRepo.findActiveTaskIdsByAssigneeId(viewer.getId()));

        List<Long> directReportIds = (role == RoleType.MANAGER && !onlyMine)
                ? scope.directReports(viewer).stream().map(Employee::getId).toList()
                : List.of();
        if (role == RoleType.MANAGER && !onlyMine && !directReportIds.isEmpty()) {
            sharedTaskIds.addAll(assignmentRepo.findActiveTaskIdsByAssigneeIds(directReportIds));
        }

        return taskRepo.findAllActiveWithAssociations().stream()
                .filter(t -> {
                    if (onlyMine || role == RoleType.EMPLOYEE) {
                        return scope.isAssignedToTask(viewer, t) || sharedTaskIds.contains(t.getId());
                    }
                    return scope.canViewTask(viewer, t) || sharedTaskIds.contains(t.getId());
                })
                .filter(t -> branchId == null
                        || (t.getBranch() != null && branchId.equals(t.getBranch().getId())))
                .filter(t -> departmentId == null
                        || (t.getDepartment() != null && departmentId.equals(t.getDepartment().getId())))
                .filter(t -> managerId == null
                        || (t.getAssignedBy() != null && managerId.equals(t.getAssignedBy().getId()))
                        || (t.getAssignedTo() != null && managerId.equals(t.getAssignedTo().getId()))
                        || (t.getAssignedTo() != null && t.getAssignedTo().getManager() != null
                                && managerId.equals(t.getAssignedTo().getManager().getId())))
                .toList();
    }
}
