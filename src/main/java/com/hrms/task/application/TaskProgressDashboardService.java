package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.task.domain.*;
import com.hrms.task.dto.*;
import com.hrms.task.infrastructure.TaskAssignmentRepository;
import com.hrms.task.infrastructure.TaskRepository;
import com.hrms.task.infrastructure.TaskSubmissionRepository;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Authoritative Task Progress service powering the redesigned Task Progress dashboard.
 * Enforces role-based access scope before applying filters, computes summary metrics across the
 * full authorized filtered dataset, and serves server-side paginated & sorted task progress rows.
 */
@Service
@RequiredArgsConstructor
public class TaskProgressDashboardService {

    private static final Map<String, String> ALLOWED_SORT_FIELDS = Map.ofEntries(
            Map.entry("id", "id"),
            Map.entry("title", "title"),
            Map.entry("name", "title"),
            Map.entry("progress", "approvedProgress"),
            Map.entry("approvedProgress", "approvedProgress"),
            Map.entry("dueDate", "dueDate"),
            Map.entry("startDate", "startDate"),
            Map.entry("updatedAt", "updatedAt"),
            Map.entry("createdAt", "createdAt"),
            Map.entry("status", "status"),
            Map.entry("priority", "priority")
    );

    private final TaskRepository taskRepo;
    private final TaskAssignmentRepository assignmentRepo;
    private final TaskSubmissionRepository submissionRepo;
    private final AccessScopeService scope;

    public record ProgressFilter(
            Long branchId,
            Long departmentId,
            Long managerId,
            Long employeeId,
            String status,
            String priority,
            LocalDate startDateFrom,
            LocalDate startDateTo,
            LocalDate dueDateFrom,
            LocalDate dueDateTo,
            Integer minProgress,
            Integer maxProgress,
            Boolean overdue,
            String reviewStatus,
            Boolean includeArchived,
            Boolean onlySubtasks,
            Boolean onlyMine,
            String search
    ) {}

    @Transactional(readOnly = true)
    public TaskProgressSummaryDto getSummary(
            String viewerEmail,
            ProgressFilter filter,
            LocalDate from,
            LocalDate to) {
        Employee viewer = scope.currentUser(viewerEmail);
        LocalDate[] range = GetEmployeeProgressUseCase.normalizeRange(from, to);

        Specification<Task> spec = buildSpecification(viewer, filter);
        List<Task> matched = taskRepo.findAll(spec);

        TaskProgressSummaryDto summary = new TaskProgressSummaryDto();
        Map<String, Long> breakdown = new LinkedHashMap<>();
        for (TaskStatus st : TaskStatus.values()) {
            breakdown.put(st.name(), 0L);
        }

        if (matched.isEmpty()) {
            summary.setStatusBreakdown(breakdown);
            summary.setDailyTrend(buildEmptyDailyTrend(range[0], range[1]));
            return summary;
        }

        LocalDateTime now = LocalDateTime.now();
        long notStarted = 0, inProgress = 0, completed = 0, overdue = 0;
        long pendingReview = 0, changeReq = 0, draft = 0, rejected = 0, cancelled = 0;
        long eligibleCount = 0;
        double weightedProgressSum = 0.0;
        double totalWeight = 0.0;

        for (Task t : matched) {
            TaskStatus st = t.getStatus() != null ? t.getStatus() : TaskStatus.PENDING_APPROVAL;
            breakdown.merge(st.name(), 1L, Long::sum);
            switch (st) {
                case DRAFT -> draft++;
                case PENDING_APPROVAL -> notStarted++;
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
            if (t.getDueDate() != null && t.getDueDate().isBefore(now) && !st.isClosedOrNonActionable()) {
                overdue++;
            }
            if (!st.isTerminalExcludedFromEligibility()) {
                eligibleCount++;
                int app = resolveApprovedProgress(t, st);
                double w = (t.getWeight() != null && t.getWeight().doubleValue() > 0)
                        ? t.getWeight().doubleValue() : 1.0;
                weightedProgressSum += app * w;
                totalWeight += w;
            }
        }

        List<Long> matchedIds = matched.stream().map(Task::getId).filter(Objects::nonNull).toList();
        long subtasksCount = 0;
        if (!matchedIds.isEmpty() && !Boolean.TRUE.equals(filter != null ? filter.onlySubtasks() : null)) {
            for (Object[] row : taskRepo.countSubtasksByParentIds(matchedIds)) {
                if (row != null && row.length >= 2 && row[1] != null) {
                    subtasksCount += ((Number) row[1]).longValue();
                }
            }
        }

        long pendingReports = 0, approvedReports = 0, rejectedReports = 0;
        if (!matchedIds.isEmpty()) {
            Object[] agg = unwrapRow(submissionRepo.countDetailedReportMetricsByTaskIds(matchedIds));
            if (agg != null && agg.length >= 4) {
                pendingReports = agg[1] != null ? ((Number) agg[1]).longValue() : 0L;
                approvedReports = agg[2] != null ? ((Number) agg[2]).longValue() : 0L;
                rejectedReports = agg[3] != null ? ((Number) agg[3]).longValue() : 0L;
            }
        }

        List<TaskSubmission> rangeSubs = matchedIds.isEmpty()
                ? List.of()
                : submissionRepo.findNonDraftByTaskIdsAndDateBetween(matchedIds, range[0], range[1]);

        summary.setTotalAssignedTasks(matched.size());
        summary.setNotStartedTasks(notStarted);
        summary.setInProgressTasks(inProgress);
        summary.setCompletedTasks(completed);
        summary.setOverdueTasks(overdue);
        summary.setPendingReviewTasks(pendingReview);
        summary.setChangeRequestedTasks(changeReq);
        summary.setDraftTasks(draft);
        summary.setRejectedTasks(rejected);
        summary.setCancelledTasks(cancelled);
        summary.setSubtasksCount(subtasksCount);
        summary.setPendingDailyReports(pendingReports);
        summary.setApprovedReports(approvedReports);
        summary.setRejectedReports(rejectedReports);
        summary.setOverallCompletionPercentage(totalWeight > 0
                ? round1(Math.max(0.0, Math.min(100.0, weightedProgressSum / totalWeight)))
                : 0.0);
        summary.setTaskCompletionRate(eligibleCount > 0
                ? round1((completed * 100.0) / eligibleCount)
                : 0.0);
        summary.setStatusBreakdown(breakdown);
        summary.setDailyTrend(buildDailyTrend(rangeSubs, range[0], range[1]));
        return summary;
    }

    @Transactional(readOnly = true)
    public TaskProgressPageResponse getPagedTasks(
            String viewerEmail,
            ProgressFilter filter,
            int page,
            int size,
            String sortParam) {
        Employee viewer = scope.currentUser(viewerEmail);
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        Pageable pageable = PageRequest.of(safePage, safeSize, parseSort(sortParam));

        Specification<Task> spec = buildSpecification(viewer, filter);
        Page<Task> resultPage = taskRepo.findAll(spec, pageable);
        List<Task> pageTasks = resultPage.getContent();

        if (pageTasks.isEmpty()) {
            return new TaskProgressPageResponse(
                    List.of(), resultPage.getNumber(), resultPage.getSize(),
                    resultPage.getTotalElements(), resultPage.getTotalPages(),
                    resultPage.isFirst(), resultPage.isLast());
        }

        List<Long> pageIds = pageTasks.stream().map(Task::getId).filter(Objects::nonNull).toList();
        Map<Long, Task> hydratedById = new HashMap<>();
        taskRepo.findAllWithAssociationsByIdIn(pageIds).forEach(t -> hydratedById.put(t.getId(), t));
        List<Task> orderedTasks = pageIds.stream()
                .map(hydratedById::get)
                .filter(Objects::nonNull)
                .toList();

        // Batch-load subtasks, report aggregates, and active assignees (zero N+1)
        Map<Long, long[]> subtaskCounts = new HashMap<>();
        for (Object[] row : taskRepo.countSubtasksByParentIds(pageIds)) {
            if (row != null && row.length >= 3 && row[0] != null) {
                long total = row[1] != null ? ((Number) row[1]).longValue() : 0L;
                long done = row[2] != null ? ((Number) row[2]).longValue() : 0L;
                subtaskCounts.put(((Number) row[0]).longValue(), new long[]{total, done});
            }
        }

        Map<Long, long[]> reportCounts = new HashMap<>();
        for (Object[] row : submissionRepo.aggregateReportCountsByTaskIds(pageIds)) {
            if (row != null && row.length >= 5 && row[0] != null) {
                Long tid = ((Number) row[0]).longValue();
                reportCounts.put(tid, new long[]{
                        row[1] != null ? ((Number) row[1]).longValue() : 0L,
                        row[2] != null ? ((Number) row[2]).longValue() : 0L,
                        row[3] != null ? ((Number) row[3]).longValue() : 0L,
                        row[4] != null ? ((Number) row[4]).longValue() : 0L
                });
            }
        }

        Map<Long, TaskSubmission> latestSubByTask = new HashMap<>();
        for (TaskSubmission s : submissionRepo.findNonDraftByTaskIds(pageIds)) {
            if (s.getTask() != null && s.getTask().getId() != null) {
                latestSubByTask.putIfAbsent(s.getTask().getId(), s);
            }
        }

        Map<Long, List<TaskAssigneeDto>> assigneesMap = new HashMap<>();
        if (assignmentRepo != null) {
            for (TaskAssignment a : assignmentRepo.findByTask_IdInAndIsActiveTrue(pageIds)) {
                if (a.getTask() == null || a.getAssignee() == null) continue;
                assigneesMap.computeIfAbsent(a.getTask().getId(), k -> new ArrayList<>())
                        .add(toAssigneeDto(a));
            }
        }

        LocalDateTime now = LocalDateTime.now();
        List<TaskProgressItemDto> items = orderedTasks.stream()
                .map(t -> toItemDto(t, subtaskCounts, reportCounts, latestSubByTask, assigneesMap, now))
                .toList();

        return new TaskProgressPageResponse(
                items,
                resultPage.getNumber(),
                resultPage.getSize(),
                resultPage.getTotalElements(),
                resultPage.getTotalPages(),
                resultPage.isFirst(),
                resultPage.isLast());
    }

    Specification<Task> buildSpecification(Employee viewer, ProgressFilter filter) {
        RoleType role = scope.roleOf(viewer);
        boolean onlyMine = Boolean.TRUE.equals(filter != null ? filter.onlyMine() : null);

        List<Long> managerVisibleIds = new ArrayList<>();
        if (role == RoleType.MANAGER) {
            managerVisibleIds.add(viewer.getId());
            if (!onlyMine) {
                scope.directReports(viewer).forEach(e -> managerVisibleIds.add(e.getId()));
            }
        }

        List<Long> viewerSharedTaskIds;
        if (assignmentRepo != null && (role == RoleType.EMPLOYEE || (role == RoleType.MANAGER && onlyMine))) {
            viewerSharedTaskIds = assignmentRepo.findActiveTaskIdsByAssigneeId(viewer.getId());
        } else if (assignmentRepo != null && role == RoleType.MANAGER && !managerVisibleIds.isEmpty()) {
            viewerSharedTaskIds = assignmentRepo.findActiveTaskIdsByAssigneeIds(managerVisibleIds);
        } else {
            viewerSharedTaskIds = List.of();
        }

        List<Long> filteredEmployeeSharedIds = (assignmentRepo != null && filter != null && filter.employeeId() != null)
                ? assignmentRepo.findActiveTaskIdsByAssigneeId(filter.employeeId())
                : List.of();

        List<Long> filteredManagerTeamSharedIds = (assignmentRepo != null && filter != null && filter.managerId() != null)
                ? assignmentRepo.findActiveTaskIdsByAssigneeManagerId(filter.managerId())
                : List.of();

        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            // Active, non-deleted (and non-archived unless explicitly requested)
            predicates.add(cb.or(cb.isFalse(root.get("isDeleted")), cb.isNull(root.get("isDeleted"))));
            if (filter == null || !Boolean.TRUE.equals(filter.includeArchived())) {
                predicates.add(cb.or(cb.isFalse(root.get("isArchived")), cb.isNull(root.get("isArchived"))));
            }

            // Parent tasks vs subtasks (avoid double counting parent + subtask on default view)
            if (filter != null && Boolean.TRUE.equals(filter.onlySubtasks())) {
                predicates.add(cb.isNotNull(root.get("parentTask")));
            } else {
                predicates.add(cb.isNull(root.get("parentTask")));
            }

            // Strict role-based scoping enforced BEFORE user filters
            if (role == RoleType.EMPLOYEE || (role == RoleType.MANAGER && onlyMine)) {
                Join<Task, Employee> empJoin = root.join("assignedTo", JoinType.LEFT);
                Predicate direct = cb.equal(empJoin.get("id"), viewer.getId());
                if (!viewerSharedTaskIds.isEmpty()) {
                    predicates.add(cb.or(direct, root.get("id").in(viewerSharedTaskIds)));
                } else {
                    predicates.add(direct);
                }
            } else if (role == RoleType.MANAGER) {
                Join<Task, Employee> empJoin = root.join("assignedTo", JoinType.LEFT);
                Predicate createdByMe = cb.equal(root.get("assignedBy").get("id"), viewer.getId());
                Predicate assignedInTeam = empJoin.get("id").in(managerVisibleIds);
                if (!viewerSharedTaskIds.isEmpty()) {
                    predicates.add(cb.or(createdByMe, assignedInTeam, root.get("id").in(viewerSharedTaskIds)));
                } else {
                    predicates.add(cb.or(createdByMe, assignedInTeam));
                }
            }

            if (filter == null) {
                return cb.and(predicates.toArray(new Predicate[0]));
            }

            if (filter.branchId() != null) {
                predicates.add(cb.equal(root.get("branch").get("id"), filter.branchId()));
            }
            if (filter.departmentId() != null) {
                predicates.add(cb.equal(root.get("department").get("id"), filter.departmentId()));
            }
            if (filter.managerId() != null) {
                Join<Task, Employee> empJoin = root.join("assignedTo", JoinType.LEFT);
                Join<Employee, Employee> empMgrJoin = empJoin.join("manager", JoinType.LEFT);
                Predicate assignedToMgr = cb.equal(empJoin.get("id"), filter.managerId());
                Predicate empReportsToMgr = cb.equal(empMgrJoin.get("id"), filter.managerId());
                Predicate assignedByMgr = cb.equal(root.get("assignedBy").get("id"), filter.managerId());
                if (!filteredManagerTeamSharedIds.isEmpty()) {
                    predicates.add(cb.or(assignedToMgr, empReportsToMgr, assignedByMgr,
                            root.get("id").in(filteredManagerTeamSharedIds)));
                } else {
                    predicates.add(cb.or(assignedToMgr, empReportsToMgr, assignedByMgr));
                }
            }
            if (filter.employeeId() != null) {
                Join<Task, Employee> empJoin = root.join("assignedTo", JoinType.LEFT);
                Predicate directAssign = cb.equal(empJoin.get("id"), filter.employeeId());
                if (!filteredEmployeeSharedIds.isEmpty()) {
                    predicates.add(cb.or(directAssign, root.get("id").in(filteredEmployeeSharedIds)));
                } else {
                    predicates.add(directAssign);
                }
            }

            if (StringUtils.hasText(filter.status()) && !"ALL".equalsIgnoreCase(filter.status())) {
                String st = filter.status().trim().toUpperCase(Locale.ROOT);
                if ("OVERDUE".equals(st)) {
                    predicates.add(cb.isNotNull(root.get("dueDate")));
                    predicates.add(cb.lessThan(root.get("dueDate"), LocalDateTime.now()));
                    predicates.add(cb.not(root.get("status").in(
                            TaskStatus.COMPLETED, TaskStatus.REJECTED, TaskStatus.CANCELLED, TaskStatus.DRAFT)));
                } else if ("PENDING_REVIEW".equals(st)) {
                    predicates.add(root.get("status").in(TaskStatus.IN_REVIEW, TaskStatus.CHANGE_REQUESTED));
                } else {
                    predicates.add(cb.equal(root.get("status"), TaskStatus.fromString(st)));
                }
            }

            if (StringUtils.hasText(filter.priority()) && !"ALL".equalsIgnoreCase(filter.priority())) {
                predicates.add(cb.equal(root.get("priority"), TaskPriority.fromString(filter.priority())));
            }

            if (filter.startDateFrom() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("startDate"), filter.startDateFrom().atStartOfDay()));
            }
            if (filter.startDateTo() != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("startDate"), filter.startDateTo().atTime(23, 59, 59)));
            }
            if (filter.dueDateFrom() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("dueDate"), filter.dueDateFrom().atStartOfDay()));
            }
            if (filter.dueDateTo() != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("dueDate"), filter.dueDateTo().atTime(23, 59, 59)));
            }

            if (filter.minProgress() != null) {
                predicates.add(cb.greaterThanOrEqualTo(
                        cb.coalesce(root.get("approvedProgress"), 0),
                        Math.max(0, Math.min(100, filter.minProgress()))));
            }
            if (filter.maxProgress() != null) {
                predicates.add(cb.lessThanOrEqualTo(
                        cb.coalesce(root.get("approvedProgress"), 0),
                        Math.max(0, Math.min(100, filter.maxProgress()))));
            }

            if (Boolean.TRUE.equals(filter.overdue())) {
                predicates.add(cb.isNotNull(root.get("dueDate")));
                predicates.add(cb.lessThan(root.get("dueDate"), LocalDateTime.now()));
                predicates.add(cb.not(root.get("status").in(
                        TaskStatus.COMPLETED, TaskStatus.REJECTED, TaskStatus.CANCELLED, TaskStatus.DRAFT)));
            } else if (Boolean.FALSE.equals(filter.overdue())) {
                predicates.add(cb.or(
                        cb.isNull(root.get("dueDate")),
                        cb.greaterThanOrEqualTo(root.get("dueDate"), LocalDateTime.now()),
                        root.get("status").in(TaskStatus.COMPLETED, TaskStatus.REJECTED, TaskStatus.CANCELLED, TaskStatus.DRAFT)));
            }

            if (StringUtils.hasText(filter.reviewStatus()) && !"ALL".equalsIgnoreCase(filter.reviewStatus())) {
                String rs = filter.reviewStatus().trim().toUpperCase(Locale.ROOT);
                Subquery<Long> sub = query.subquery(Long.class);
                Root<TaskSubmission> subRoot = sub.from(TaskSubmission.class);
                sub.select(cb.literal(1L));
                Predicate sameTask = cb.equal(subRoot.get("task").get("id"), root.get("id"));
                Predicate nonDraft = cb.or(cb.isFalse(subRoot.get("isDraft")), cb.isNull(subRoot.get("isDraft")));
                if ("PENDING_REVIEW".equals(rs) || "SUBMITTED".equals(rs)) {
                    sub.where(sameTask, nonDraft, cb.equal(subRoot.get("status"), SubmissionStatus.SUBMITTED));
                    predicates.add(cb.or(
                            root.get("status").in(TaskStatus.IN_REVIEW, TaskStatus.CHANGE_REQUESTED),
                            cb.exists(sub)));
                } else if ("APPROVED".equals(rs)) {
                    sub.where(sameTask, nonDraft, cb.equal(subRoot.get("status"), SubmissionStatus.APPROVED));
                    predicates.add(cb.exists(sub));
                } else if ("CHANGES_REQUESTED".equals(rs) || "REJECTED".equals(rs)) {
                    sub.where(sameTask, nonDraft, cb.equal(subRoot.get("status"), SubmissionStatus.REJECTED));
                    predicates.add(cb.or(
                            cb.equal(root.get("status"), TaskStatus.CHANGE_REQUESTED),
                            cb.exists(sub)));
                }
            }

            if (StringUtils.hasText(filter.search())) {
                String pattern = "%" + filter.search().trim().toLowerCase(Locale.ROOT) + "%";
                Join<Task, Employee> empJoin = root.join("assignedTo", JoinType.LEFT);
                predicates.add(cb.or(
                        cb.like(cb.lower(cb.coalesce(root.get("title"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("taskCode"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("description"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(empJoin.get("firstName"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(empJoin.get("lastName"), "")), pattern)
                ));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    private TaskProgressItemDto toItemDto(
            Task t,
            Map<Long, long[]> subtaskCounts,
            Map<Long, long[]> reportCounts,
            Map<Long, TaskSubmission> latestSubByTask,
            Map<Long, List<TaskAssigneeDto>> assigneesMap,
            LocalDateTime now) {
        TaskProgressItemDto dto = new TaskProgressItemDto();
        dto.setId(t.getId());
        dto.setTaskCode(StringUtils.hasText(t.getTaskCode()) ? t.getTaskCode() : String.format("TSK-%04d", t.getId()));
        dto.setTitle(t.getTitle());
        TaskStatus st = t.getStatus() != null ? t.getStatus() : TaskStatus.PENDING_APPROVAL;
        dto.setStatus(st.name());
        dto.setLifecycleState(st.getLifecycleState());
        dto.setPriority(t.getPriority() != null ? t.getPriority().name() : null);

        if (t.getAssignedTo() != null) {
            Employee emp = t.getAssignedTo();
            dto.setAssignedToId(emp.getId());
            dto.setAssignedToName(emp.getFullName());
            if (emp.getManager() != null) {
                dto.setManagerId(emp.getManager().getId());
                dto.setManagerName(emp.getManager().getFullName());
            }
        }
        if (t.getAssignedBy() != null) {
            dto.setAssignedById(t.getAssignedBy().getId());
            dto.setAssignedByName(t.getAssignedBy().getFullName());
            if (dto.getManagerId() == null) {
                dto.setManagerId(t.getAssignedBy().getId());
                dto.setManagerName(t.getAssignedBy().getFullName());
            }
        }
        if (t.getDepartment() != null) {
            dto.setDepartmentId(t.getDepartment().getId());
            dto.setDepartmentName(t.getDepartment().getName());
        }
        if (t.getBranch() != null) {
            dto.setBranchId(t.getBranch().getId());
            dto.setBranchName(t.getBranch().getName());
        }
        if (t.getParentTask() != null) {
            dto.setParentTaskId(t.getParentTask().getId());
            dto.setParentTaskTitle(t.getParentTask().getTitle());
        }

        long[] subCnt = subtaskCounts.get(t.getId());
        if (subCnt != null) {
            dto.setSubtaskCount((int) subCnt[0]);
            dto.setCompletedSubtaskCount((int) subCnt[1]);
        }

        int app = resolveApprovedProgress(t, st);
        int rep = t.getReportedProgress() != null ? Math.max(0, Math.min(100, t.getReportedProgress())) : app;
        dto.setApprovedProgress(app);
        dto.setReportedProgress(Math.max(app, rep));
        dto.setWeight(t.getWeight());
        dto.setStartDate(t.getStartDate());
        dto.setDueDate(t.getDueDate());
        dto.setCompletedAt(t.getCompletedAt());
        dto.setUpdatedAt(t.getUpdatedAt());
        dto.setOverdue(t.getDueDate() != null && t.getDueDate().isBefore(now) && !st.isClosedOrNonActionable());
        dto.setArchived(Boolean.TRUE.equals(t.getIsArchived()));

        long[] repCnt = reportCounts.get(t.getId());
        if (repCnt != null) {
            dto.setTotalReportsCount((int) repCnt[0]);
            dto.setPendingReportsCount((int) repCnt[1]);
            dto.setApprovedReportsCount((int) repCnt[2]);
            dto.setRejectedReportsCount((int) repCnt[3]);
        }

        TaskSubmission latestSub = latestSubByTask.get(t.getId());
        if (latestSub != null) {
            dto.setLatestReportStatus(latestSub.getStatus() != null ? latestSub.getStatus().name() : null);
            dto.setLatestReportDate(latestSub.getWorkDate() != null ? latestSub.getWorkDate() : latestSub.getSubmissionDate());
        }

        dto.setAssignees(assigneesMap.getOrDefault(t.getId(), List.of()));
        return dto;
    }

    private int resolveApprovedProgress(Task t, TaskStatus st) {
        if (st == TaskStatus.COMPLETED) return 100;
        if (st == TaskStatus.CANCELLED || st == TaskStatus.REJECTED || st == TaskStatus.DRAFT) return 0;
        Integer raw = t.getApprovedProgress() != null ? t.getApprovedProgress() : t.getProgress();
        return raw != null ? Math.max(0, Math.min(100, raw)) : 0;
    }

    private List<DailyProgressPoint> buildDailyTrend(List<TaskSubmission> subs, LocalDate from, LocalDate to) {
        Map<LocalDate, List<TaskSubmission>> byDay = subs.stream()
                .filter(s -> (s.getWorkDate() != null ? s.getWorkDate() : s.getSubmissionDate()) != null)
                .collect(Collectors.groupingBy(s -> s.getWorkDate() != null ? s.getWorkDate() : s.getSubmissionDate()));

        List<DailyProgressPoint> list = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            List<TaskSubmission> day = byDay.getOrDefault(d, List.of());
            DailyProgressPoint pt = new DailyProgressPoint();
            pt.setDate(d);
            pt.setSubmissions(day.size());
            pt.setApproved((int) day.stream().filter(s -> s.getStatus() == SubmissionStatus.APPROVED).count());
            pt.setHoursSpent(round1(day.stream().mapToDouble(s -> s.getHoursSpent() != null ? s.getHoursSpent() : 0.0).sum()));
            pt.setAvgProgress(round1(day.stream()
                    .filter(s -> s.getStatus() == SubmissionStatus.APPROVED)
                    .mapToInt(s -> s.getApprovedProgressSnapshot() != null
                            ? s.getApprovedProgressSnapshot()
                            : (s.getProgressPercent() != null ? s.getProgressPercent() : 0))
                    .average().orElse(0.0)));
            list.add(pt);
        }
        return list;
    }

    private List<DailyProgressPoint> buildEmptyDailyTrend(LocalDate from, LocalDate to) {
        return buildDailyTrend(List.of(), from, to);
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
        return dto;
    }

    private Sort parseSort(String sortParam) {
        if (!StringUtils.hasText(sortParam)) {
            return Sort.by(Sort.Order.desc("updatedAt"), Sort.Order.desc("id"));
        }
        String[] parts = sortParam.split(",");
        String field = parts[0].trim();
        String mapped = ALLOWED_SORT_FIELDS.get(field);
        if (mapped == null) {
            throw scope.badRequest("Invalid sort field: " + field + ". Allowed: " + ALLOWED_SORT_FIELDS.keySet());
        }
        Sort.Direction dir = (parts.length > 1 && "asc".equalsIgnoreCase(parts[1].trim()))
                ? Sort.Direction.ASC
                : Sort.Direction.DESC;
        return Sort.by(new Sort.Order(dir, mapped), Sort.Order.desc("id"));
    }

    private Object[] unwrapRow(Object[] row) {
        if (row != null && row.length == 1 && row[0] instanceof Object[] nested) {
            return nested;
        }
        return row;
    }

    private static double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}
