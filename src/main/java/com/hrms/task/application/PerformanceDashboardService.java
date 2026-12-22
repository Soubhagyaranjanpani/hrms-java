package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.task.domain.RoleType;
import com.hrms.task.dto.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Authoritative Performance Dashboard service providing:
 * - Role-scoped, backend-filtered, volume-weighted performance overviews
 * - Server-side paginated & sorted Employee Performance
 * - Server-side paginated & sorted Manager Performance
 * - Department-wise & branch-wise performance breakdowns
 * - CSV export for authorized scopes
 */
@Service
@RequiredArgsConstructor
public class PerformanceDashboardService {

    private final AccessScopeService scope;
    private final EmployeeRepository employeeRepo;
    private final TaskPerformanceService taskPerformanceService;

    public record PerfFilter(
            Long branchId,
            Long departmentId,
            Long managerId,
            Long employeeId,
            String status,
            Double minScore,
            Double maxScore,
            String search
    ) {}

    @Transactional(readOnly = true)
    public PerformanceDashboardDto getDashboard(
            String viewerEmail,
            PerfFilter filter,
            LocalDate periodStart,
            LocalDate periodEnd) {
        Employee viewer = scope.currentUser(viewerEmail);
        RoleType role = scope.roleOf(viewer);

        List<Employee> orgPool = loadOrgEmployees();
        List<Employee> scopedEmployees = resolveScopedEmployees(viewer, role, orgPool, filter);
        List<TaskPerformanceSummaryDto> allSummaries =
                taskPerformanceService.computeBatchSummaries(scopedEmployees, periodStart, periodEnd);
        List<TaskPerformanceSummaryDto> filteredSummaries = applyMetricFilters(allSummaries, filter);

        List<Employee> scopedManagers = resolveScopedManagers(viewer, role, orgPool, filter);
        List<ManagerPerformanceDto> managerPerfs = scopedManagers.isEmpty()
                ? List.of()
                : taskPerformanceService.computeManagerPerformances(scopedManagers, orgPool, periodStart, periodEnd);

        PerformanceDashboardDto dto = new PerformanceDashboardDto();
        dto.setScoringPolicy(taskPerformanceService.getCurrentPolicy());
        dto.setTotalEmployeesInScope(filteredSummaries.size());
        dto.setTotalManagersInScope(managerPerfs.size());

        int evaluated = 0;
        int insufficient = 0;
        long totalEligible = 0;
        long totalCompleted = 0;
        long totalOverdue = 0;
        long completedWithDue = 0;
        long onTimeCompleted = 0;
        double progressWeightedSum = 0.0;
        long progressWeight = 0;
        double scoreSum = 0.0;
        int scoreCnt = 0;
        double ratingSum = 0.0;
        int ratingCnt = 0;
        long outstanding = 0;

        for (TaskPerformanceSummaryDto s : filteredSummaries) {
            if (s.isHasEvaluationData()) {
                evaluated++;
            } else {
                insufficient++;
            }
            totalEligible += s.getEligibleTasks();
            totalCompleted += s.getCompletedTasks();
            totalOverdue += s.getOverdueTasks();
            onTimeCompleted += s.getOnTimeCompletedTasks();
            completedWithDue += s.getCompletedWithValidDueDate();
            if (s.getEligibleTasks() > 0 && s.getAvgApprovedProgress() != null) {
                progressWeightedSum += s.getAvgApprovedProgress() * s.getEligibleTasks();
                progressWeight += s.getEligibleTasks();
            }
            if (s.getCompositeScore() != null) {
                scoreSum += s.getCompositeScore();
                scoreCnt++;
            }
            if (s.getDerivedRatingOutOf5() != null) {
                ratingSum += s.getDerivedRatingOutOf5();
                ratingCnt++;
                if (s.getDerivedRatingOutOf5() >= 4.5) {
                    outstanding++;
                }
            }
        }

        long pendingReviewWorkload = managerPerfs.stream()
                .mapToLong(ManagerPerformanceDto::getPendingReviewWorkload)
                .sum();
        if (pendingReviewWorkload == 0) {
            pendingReviewWorkload = filteredSummaries.stream()
                    .mapToLong(TaskPerformanceSummaryDto::getPendingReportReviews)
                    .sum();
        }

        dto.setEvaluatedEmployeesCount(evaluated);
        dto.setInsufficientDataEmployeesCount(insufficient);
        dto.setTotalEligibleTasks(totalEligible);
        dto.setTotalCompletedTasks(totalCompleted);
        dto.setTotalOverdueTasks(totalOverdue);
        dto.setPendingReviewWorkload(pendingReviewWorkload);
        dto.setCompletedReviewsCount(evaluated);
        dto.setOutstandingCount(outstanding);

        dto.setOverallCompletionRate(totalEligible > 0 ? round2((totalCompleted * 100.0) / totalEligible) : null);
        dto.setOverallOnTimeDeliveryRate(completedWithDue > 0 ? round2((onTimeCompleted * 100.0) / completedWithDue) : null);
        dto.setOverallApprovedProgress(progressWeight > 0 ? round2(progressWeightedSum / progressWeight) : null);
        dto.setOverallCompositeScore(scoreCnt > 0 ? round2(scoreSum / scoreCnt) : null);
        dto.setOverallAvgRating(ratingCnt > 0 ? round2(ratingSum / ratingCnt) : null);

        dto.setMonthlyTrend(aggregateMonthlyTrend(filteredSummaries));
        dto.setTopPerformers(buildTopPerformers(filteredSummaries));
        dto.setDepartmentBreakdown(buildDepartmentBreakdown(filteredSummaries));
        return dto;
    }

    @Transactional(readOnly = true)
    public PerformancePageResponse<TaskPerformanceSummaryDto> getEmployeesPaged(
            String viewerEmail,
            PerfFilter filter,
            LocalDate periodStart,
            LocalDate periodEnd,
            int page,
            int size,
            String sortParam) {
        Employee viewer = scope.currentUser(viewerEmail);
        RoleType role = scope.roleOf(viewer);

        List<Employee> orgPool = loadOrgEmployees();
        List<Employee> scoped = resolveScopedEmployees(viewer, role, orgPool, filter);
        List<TaskPerformanceSummaryDto> summaries =
                taskPerformanceService.computeBatchSummaries(scoped, periodStart, periodEnd);
        List<TaskPerformanceSummaryDto> filtered = new ArrayList<>(applyMetricFilters(summaries, filter));

        sortEmployeeSummaries(filtered, sortParam);

        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        int total = filtered.size();
        int totalPages = total == 0 ? 0 : (int) Math.ceil((double) total / safeSize);
        int fromIdx = Math.min(safePage * safeSize, total);
        int toIdx = Math.min(fromIdx + safeSize, total);

        List<TaskPerformanceSummaryDto> pageSlice = filtered.subList(fromIdx, toIdx).stream()
                .map(this::toCompactListRow)
                .toList();

        return new PerformancePageResponse<>(
                pageSlice,
                safePage,
                safeSize,
                total,
                totalPages,
                safePage == 0,
                totalPages == 0 || safePage >= totalPages - 1
        );
    }

    @Transactional(readOnly = true)
    public PerformancePageResponse<ManagerPerformanceDto> getManagersPaged(
            String viewerEmail,
            PerfFilter filter,
            LocalDate periodStart,
            LocalDate periodEnd,
            int page,
            int size,
            String sortParam) {
        Employee viewer = scope.currentUser(viewerEmail);
        RoleType role = scope.roleOf(viewer);
        if (role == RoleType.EMPLOYEE) {
            throw scope.forbidden("Employees cannot access manager performance records");
        }

        List<Employee> orgPool = loadOrgEmployees();
        List<Employee> scopedManagers = resolveScopedManagers(viewer, role, orgPool, filter);
        List<ManagerPerformanceDto> raw = scopedManagers.isEmpty()
                ? List.of()
                : taskPerformanceService.computeManagerPerformances(scopedManagers, orgPool, periodStart, periodEnd);

        List<ManagerPerformanceDto> filtered = new ArrayList<>(applyManagerFilters(raw, filter));
        sortManagerSummaries(filtered, sortParam);

        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        int total = filtered.size();
        int totalPages = total == 0 ? 0 : (int) Math.ceil((double) total / safeSize);
        int fromIdx = Math.min(safePage * safeSize, total);
        int toIdx = Math.min(fromIdx + safeSize, total);

        return new PerformancePageResponse<>(
                filtered.subList(fromIdx, toIdx),
                safePage,
                safeSize,
                total,
                totalPages,
                safePage == 0,
                totalPages == 0 || safePage >= totalPages - 1
        );
    }

    @Transactional(readOnly = true)
    public List<DepartmentPerformanceDto> getDepartments(
            String viewerEmail, Long branchId, LocalDate periodStart, LocalDate periodEnd) {
        Employee viewer = scope.currentUser(viewerEmail);
        RoleType role = scope.roleOf(viewer);
        PerfFilter filter = new PerfFilter(branchId, null, null, null, null, null, null, null);
        List<Employee> orgPool = loadOrgEmployees();
        List<Employee> scoped = resolveScopedEmployees(viewer, role, orgPool, filter);
        List<TaskPerformanceSummaryDto> summaries =
                taskPerformanceService.computeBatchSummaries(scoped, periodStart, periodEnd);
        return buildDepartmentBreakdown(summaries);
    }

    @Transactional(readOnly = true)
    public String exportCsv(
            String viewerEmail,
            PerfFilter filter,
            LocalDate periodStart,
            LocalDate periodEnd) {
        Employee viewer = scope.currentUser(viewerEmail);
        RoleType role = scope.roleOf(viewer);
        List<Employee> orgPool = loadOrgEmployees();
        List<Employee> scoped = resolveScopedEmployees(viewer, role, orgPool, filter);
        List<TaskPerformanceSummaryDto> summaries = applyMetricFilters(
                taskPerformanceService.computeBatchSummaries(scoped, periodStart, periodEnd), filter);

        StringBuilder sb = new StringBuilder();
        sb.append("Employee Code,Employee Name,Role,Department,Branch,Assigned Tasks,Eligible Tasks,Completed Tasks,Overdue Tasks,Completion Rate %,On-Time Delivery %,Avg Approved Progress %,Daily Reports Submitted,Daily Reports Approved,Pending Reviews,Revisions,Composite Score,Rating (/5),Status\n");
        for (TaskPerformanceSummaryDto s : summaries) {
            sb.append(csv(s.getEmployeeCode())).append(',')
              .append(csv(s.getEmployeeName())).append(',')
              .append(csv(s.getRoleName())).append(',')
              .append(csv(s.getDepartmentName())).append(',')
              .append(csv(s.getBranchName())).append(',')
              .append(s.getTotalAssignedTasks()).append(',')
              .append(s.getEligibleTasks()).append(',')
              .append(s.getCompletedTasks()).append(',')
              .append(s.getOverdueTasks()).append(',')
              .append(s.getTaskCompletionRate() != null ? s.getTaskCompletionRate() : "").append(',')
              .append(s.getOnTimeDeliveryRate() != null ? s.getOnTimeDeliveryRate() : "").append(',')
              .append(s.getAvgApprovedProgress() != null ? s.getAvgApprovedProgress() : "").append(',')
              .append(s.getDailyReportsSubmitted()).append(',')
              .append(s.getDailyReportsApproved()).append(',')
              .append(s.getPendingReportReviews()).append(',')
              .append(s.getRevisionRequestsCount()).append(',')
              .append(s.getCompositeScore() != null ? s.getCompositeScore() : "").append(',')
              .append(s.getDerivedRatingOutOf5() != null ? s.getDerivedRatingOutOf5() : "").append(',')
              .append(csv(s.getCalculationStatus()))
              .append('\n');
        }
        return sb.toString();
    }

    private List<Employee> loadOrgEmployees() {
        return employeeRepo.findByIsActiveTrueAndIsDeletedFalse().stream()
                .filter(e -> !Boolean.TRUE.equals(e.getIsRetirement()))
                .toList();
    }

    private List<Employee> resolveScopedEmployees(
            Employee viewer, RoleType role, List<Employee> orgPool, PerfFilter filter) {
        List<Employee> base = switch (role) {
            case ADMIN, HR -> orgPool.stream()
                    .filter(e -> {
                        RoleType rt = scope.roleOf(e);
                        return rt == RoleType.EMPLOYEE || rt == RoleType.MANAGER;
                    })
                    .toList();
            case MANAGER -> {
                List<Employee> team = new ArrayList<>();
                team.add(viewer);
                for (Employee e : orgPool) {
                    if (e.getManager() != null && Objects.equals(e.getManager().getId(), viewer.getId())
                            && !Objects.equals(e.getId(), viewer.getId())) {
                        team.add(e);
                    }
                }
                yield team;
            }
            case EMPLOYEE -> List.of(viewer);
        };

        if (filter == null) return base;

        return base.stream()
                .filter(e -> filter.branchId() == null
                        || (e.getBranch() != null && filter.branchId().equals(e.getBranch().getId())))
                .filter(e -> filter.departmentId() == null
                        || (e.getDepartment() != null && filter.departmentId().equals(e.getDepartment().getId())))
                .filter(e -> filter.managerId() == null
                        || (e.getManager() != null && filter.managerId().equals(e.getManager().getId()))
                        || filter.managerId().equals(e.getId()))
                .filter(e -> filter.employeeId() == null || filter.employeeId().equals(e.getId()))
                .filter(e -> {
                    if (!StringUtils.hasText(filter.search())) return true;
                    String q = filter.search().trim().toLowerCase(Locale.ROOT);
                    String name = e.getFullName() != null ? e.getFullName().toLowerCase(Locale.ROOT) : "";
                    String code = e.getEmployeeCode() != null ? e.getEmployeeCode().toLowerCase(Locale.ROOT) : "";
                    String dept = e.getDepartment() != null && e.getDepartment().getName() != null
                            ? e.getDepartment().getName().toLowerCase(Locale.ROOT) : "";
                    return name.contains(q) || code.contains(q) || dept.contains(q);
                })
                .toList();
    }

    private List<Employee> resolveScopedManagers(
            Employee viewer, RoleType role, List<Employee> orgPool, PerfFilter filter) {
        if (role == RoleType.EMPLOYEE) {
            return List.of();
        }
        List<Employee> base = (role == RoleType.MANAGER)
                ? List.of(viewer)
                : orgPool.stream().filter(e -> scope.roleOf(e) == RoleType.MANAGER).toList();

        if (filter == null) return base;
        return base.stream()
                .filter(m -> filter.branchId() == null
                        || (m.getBranch() != null && filter.branchId().equals(m.getBranch().getId())))
                .filter(m -> filter.departmentId() == null
                        || (m.getDepartment() != null && filter.departmentId().equals(m.getDepartment().getId())))
                .filter(m -> filter.managerId() == null || filter.managerId().equals(m.getId()))
                .filter(m -> {
                    if (!StringUtils.hasText(filter.search())) return true;
                    String q = filter.search().trim().toLowerCase(Locale.ROOT);
                    String name = m.getFullName() != null ? m.getFullName().toLowerCase(Locale.ROOT) : "";
                    String code = m.getEmployeeCode() != null ? m.getEmployeeCode().toLowerCase(Locale.ROOT) : "";
                    String dept = m.getDepartment() != null && m.getDepartment().getName() != null
                            ? m.getDepartment().getName().toLowerCase(Locale.ROOT) : "";
                    return name.contains(q) || code.contains(q) || dept.contains(q);
                })
                .toList();
    }

    private List<TaskPerformanceSummaryDto> applyMetricFilters(
            List<TaskPerformanceSummaryDto> list, PerfFilter filter) {
        if (filter == null) return list;
        return list.stream()
                .filter(s -> {
                    if (filter.minScore() != null) {
                        if (s.getCompositeScore() == null || s.getCompositeScore() < filter.minScore()) return false;
                    }
                    if (filter.maxScore() != null) {
                        if (s.getCompositeScore() == null || s.getCompositeScore() > filter.maxScore()) return false;
                    }
                    if (StringUtils.hasText(filter.status()) && !"ALL".equalsIgnoreCase(filter.status())) {
                        String st = filter.status().trim().toUpperCase(Locale.ROOT);
                        if ("EVALUATED".equals(st) && !s.isHasEvaluationData()) return false;
                        if ("NO_DATA".equals(st) && s.isHasEvaluationData()) return false;
                        if ("OUTSTANDING".equals(st)
                                && (s.getDerivedRatingOutOf5() == null || s.getDerivedRatingOutOf5() < 4.5)) return false;
                    }
                    return true;
                })
                .toList();
    }

    private List<ManagerPerformanceDto> applyManagerFilters(
            List<ManagerPerformanceDto> list, PerfFilter filter) {
        if (filter == null) return list;
        return list.stream()
                .filter(m -> {
                    if (filter.minScore() != null) {
                        if (m.getCompositeScore() == null || m.getCompositeScore() < filter.minScore()) return false;
                    }
                    if (filter.maxScore() != null) {
                        if (m.getCompositeScore() == null || m.getCompositeScore() > filter.maxScore()) return false;
                    }
                    return true;
                })
                .toList();
    }

    private void sortEmployeeSummaries(List<TaskPerformanceSummaryDto> list, String sortParam) {
        String field = "performance";
        boolean asc = false;
        if (StringUtils.hasText(sortParam)) {
            String[] parts = sortParam.split(",");
            field = parts[0].trim();
            asc = parts.length > 1 && "asc".equalsIgnoreCase(parts[1].trim());
        }
        Comparator<TaskPerformanceSummaryDto> cmp = switch (field) {
            case "name", "employeeName" -> Comparator.comparing(
                    s -> s.getEmployeeName() != null ? s.getEmployeeName().toLowerCase(Locale.ROOT) : "");
            case "progress", "avgApprovedProgress" -> Comparator.comparing(
                    TaskPerformanceSummaryDto::getAvgApprovedProgress,
                    Comparator.nullsLast(Double::compareTo));
            case "completionRate", "taskCompletionRate" -> Comparator.comparing(
                    TaskPerformanceSummaryDto::getTaskCompletionRate,
                    Comparator.nullsLast(Double::compareTo));
            case "onTimeDeliveryRate" -> Comparator.comparing(
                    TaskPerformanceSummaryDto::getOnTimeDeliveryRate,
                    Comparator.nullsLast(Double::compareTo));
            case "completedTasks" -> Comparator.comparingInt(TaskPerformanceSummaryDto::getCompletedTasks);
            case "overdueTasks" -> Comparator.comparingInt(TaskPerformanceSummaryDto::getOverdueTasks);
            default -> Comparator.comparing(
                    TaskPerformanceSummaryDto::getCompositeScore,
                    Comparator.nullsFirst(Double::compareTo));
        };
        if (!asc && !"name".equals(field) && !"employeeName".equals(field)) {
            cmp = cmp.reversed();
        } else if (!asc && ("name".equals(field) || "employeeName".equals(field))) {
            cmp = cmp.reversed();
        }
        if (StringUtils.hasText(sortParam) == false) {
            cmp = Comparator.comparing(
                    TaskPerformanceSummaryDto::getCompositeScore,
                    Comparator.nullsLast(Comparator.reverseOrder()));
        }
        list.sort(cmp.thenComparing(TaskPerformanceSummaryDto::getEmployeeId, Comparator.nullsLast(Long::compareTo)));
    }

    private void sortManagerSummaries(List<ManagerPerformanceDto> list, String sortParam) {
        String field = "performance";
        boolean asc = false;
        if (StringUtils.hasText(sortParam)) {
            String[] parts = sortParam.split(",");
            field = parts[0].trim();
            asc = parts.length > 1 && "asc".equalsIgnoreCase(parts[1].trim());
        }
        Comparator<ManagerPerformanceDto> cmp = switch (field) {
            case "name", "managerName" -> Comparator.comparing(
                    m -> m.getManagerName() != null ? m.getManagerName().toLowerCase(Locale.ROOT) : "");
            case "progress", "teamAvgApprovedProgress" -> Comparator.comparing(
                    ManagerPerformanceDto::getTeamAvgApprovedProgress,
                    Comparator.nullsLast(Double::compareTo));
            case "teamCompletionRate" -> Comparator.comparing(
                    ManagerPerformanceDto::getTeamCompletionRate,
                    Comparator.nullsLast(Double::compareTo));
            case "teamDeadlineComplianceRate" -> Comparator.comparing(
                    ManagerPerformanceDto::getTeamDeadlineComplianceRate,
                    Comparator.nullsLast(Double::compareTo));
            case "pendingReviewWorkload" -> Comparator.comparingInt(ManagerPerformanceDto::getPendingReviewWorkload);
            case "avgReviewTurnaroundHours" -> Comparator.comparing(
                    ManagerPerformanceDto::getAvgReviewTurnaroundHours,
                    Comparator.nullsLast(Double::compareTo));
            default -> Comparator.comparing(
                    ManagerPerformanceDto::getCompositeScore,
                    Comparator.nullsLast(Double::compareTo));
        };
        if (!asc) {
            cmp = cmp.reversed();
        }
        if (!StringUtils.hasText(sortParam)) {
            cmp = Comparator.comparing(
                    ManagerPerformanceDto::getCompositeScore,
                    Comparator.nullsLast(Comparator.reverseOrder()));
        }
        list.sort(cmp.thenComparing(ManagerPerformanceDto::getManagerId, Comparator.nullsLast(Long::compareTo)));
    }

    private TaskPerformanceSummaryDto toCompactListRow(TaskPerformanceSummaryDto src) {
        TaskPerformanceSummaryDto copy = new TaskPerformanceSummaryDto();
        copy.setEmployeeId(src.getEmployeeId());
        copy.setEmployeeCode(src.getEmployeeCode());
        copy.setEmployeeName(src.getEmployeeName());
        copy.setRoleName(src.getRoleName());
        copy.setDepartmentId(src.getDepartmentId());
        copy.setDepartmentName(src.getDepartmentName());
        copy.setBranchId(src.getBranchId());
        copy.setBranchName(src.getBranchName());
        copy.setPeriodStart(src.getPeriodStart());
        copy.setPeriodEnd(src.getPeriodEnd());
        copy.setTotalAssignedTasks(src.getTotalAssignedTasks());
        copy.setEligibleTasks(src.getEligibleTasks());
        copy.setCompletedTasks(src.getCompletedTasks());
        copy.setPendingTasks(src.getPendingTasks());
        copy.setOverdueTasks(src.getOverdueTasks());
        copy.setOnTimeCompletedTasks(src.getOnTimeCompletedTasks());
        copy.setLateCompletedTasks(src.getLateCompletedTasks());
        copy.setCompletedWithValidDueDate(src.getCompletedWithValidDueDate());
        copy.setTaskCompletionRate(src.getTaskCompletionRate());
        copy.setOnTimeDeliveryRate(src.getOnTimeDeliveryRate());
        copy.setAvgApprovedProgress(src.getAvgApprovedProgress());
        copy.setReportApprovalRate(src.getReportApprovalRate());
        copy.setReportingConsistencyRate(src.getReportingConsistencyRate());
        copy.setDailyReportsSubmitted(src.getDailyReportsSubmitted());
        copy.setDailyReportsApproved(src.getDailyReportsApproved());
        copy.setDailyReportsRejected(src.getDailyReportsRejected());
        copy.setPendingReportReviews(src.getPendingReportReviews());
        copy.setRevisionRequestsCount(src.getRevisionRequestsCount());
        copy.setManagerQualityRating(src.getManagerQualityRating());
        copy.setManagerQualityRatingOutOf5(src.getManagerQualityRatingOutOf5());
        copy.setActualHours(src.getActualHours());
        copy.setEstimatedHours(src.getEstimatedHours());
        copy.setCompositeScore(src.getCompositeScore());
        copy.setDerivedRatingOutOf5(src.getDerivedRatingOutOf5());
        copy.setHasEvaluationData(src.isHasEvaluationData());
        copy.setCalculationStatus(src.getCalculationStatus());
        copy.setTaskContributions(List.of());
        copy.setRecentFeedback(List.of());
        copy.setMonthlyTrend(List.of());
        return copy;
    }

    private List<TaskPerformanceSummaryDto.MonthlyTrendPoint> aggregateMonthlyTrend(
            List<TaskPerformanceSummaryDto> summaries) {
        Map<String, List<TaskPerformanceSummaryDto.MonthlyTrendPoint>> byMonth = new LinkedHashMap<>();
        for (TaskPerformanceSummaryDto s : summaries) {
            if (s.getMonthlyTrend() == null) continue;
            for (TaskPerformanceSummaryDto.MonthlyTrendPoint pt : s.getMonthlyTrend()) {
                byMonth.computeIfAbsent(pt.getYearMonth(), k -> new ArrayList<>()).add(pt);
            }
        }
        List<TaskPerformanceSummaryDto.MonthlyTrendPoint> result = new ArrayList<>();
        for (Map.Entry<String, List<TaskPerformanceSummaryDto.MonthlyTrendPoint>> en : byMonth.entrySet()) {
            List<TaskPerformanceSummaryDto.MonthlyTrendPoint> pts = en.getValue();
            TaskPerformanceSummaryDto.MonthlyTrendPoint agg = new TaskPerformanceSummaryDto.MonthlyTrendPoint();
            agg.setYearMonth(en.getKey());
            agg.setLabel(pts.get(0).getLabel());
            int eligible = pts.stream().mapToInt(TaskPerformanceSummaryDto.MonthlyTrendPoint::getEligibleTasks).sum();
            int completed = pts.stream().mapToInt(TaskPerformanceSummaryDto.MonthlyTrendPoint::getCompletedTasks).sum();
            int sub = pts.stream().mapToInt(TaskPerformanceSummaryDto.MonthlyTrendPoint::getReportsSubmitted).sum();
            int app = pts.stream().mapToInt(TaskPerformanceSummaryDto.MonthlyTrendPoint::getReportsApproved).sum();
            agg.setEligibleTasks(eligible);
            agg.setCompletedTasks(completed);
            agg.setReportsSubmitted(sub);
            agg.setReportsApproved(app);
            agg.setCompletionRate(eligible > 0 ? round2((completed * 100.0) / eligible) : null);

            double progWeighted = 0.0;
            int progW = 0;
            for (TaskPerformanceSummaryDto.MonthlyTrendPoint pt : pts) {
                if (pt.getEligibleTasks() > 0 && pt.getAvgApprovedProgress() != null) {
                    progWeighted += pt.getAvgApprovedProgress() * pt.getEligibleTasks();
                    progW += pt.getEligibleTasks();
                }
            }
            agg.setAvgApprovedProgress(progW > 0 ? round2(progWeighted / progW) : null);

            List<Double> onTimes = pts.stream()
                    .map(TaskPerformanceSummaryDto.MonthlyTrendPoint::getOnTimeDeliveryRate)
                    .filter(Objects::nonNull)
                    .toList();
            agg.setOnTimeDeliveryRate(!onTimes.isEmpty()
                    ? round2(onTimes.stream().mapToDouble(Double::doubleValue).average().orElse(0.0))
                    : null);
            result.add(agg);
        }
        return result;
    }

    private List<TopPerformerResponse> buildTopPerformers(List<TaskPerformanceSummaryDto> summaries) {
        return summaries.stream()
                .filter(TaskPerformanceSummaryDto::isHasEvaluationData)
                .filter(s -> s.getCompositeScore() != null)
                .sorted(Comparator.comparing(TaskPerformanceSummaryDto::getCompositeScore, Comparator.reverseOrder())
                        .thenComparing(TaskPerformanceSummaryDto::getCompletedTasks, Comparator.reverseOrder()))
                .limit(3)
                .map(s -> {
                    TopPerformerResponse tp = new TopPerformerResponse();
                    tp.setEmployeeId(s.getEmployeeId());
                    tp.setName(s.getEmployeeName());
                    tp.setDepartment(s.getDepartmentName() != null ? s.getDepartmentName() : "");
                    tp.setRating(s.getDerivedRatingOutOf5());
                    tp.setImprovementPercent(s.getTaskCompletionRate() != null
                            ? Math.round(s.getTaskCompletionRate()) + "%"
                            : null);
                    return tp;
                })
                .toList();
    }

    private List<DepartmentPerformanceDto> buildDepartmentBreakdown(List<TaskPerformanceSummaryDto> summaries) {
        Map<String, List<TaskPerformanceSummaryDto>> byDept = summaries.stream()
                .collect(Collectors.groupingBy(
                        s -> (s.getDepartmentId() != null ? s.getDepartmentId() : -1L)
                                + "#" + (s.getDepartmentName() != null ? s.getDepartmentName() : "Unassigned"),
                        LinkedHashMap::new,
                        Collectors.toList()
                ));

        List<DepartmentPerformanceDto> rows = new ArrayList<>();
        for (List<TaskPerformanceSummaryDto> group : byDept.values()) {
            TaskPerformanceSummaryDto first = group.get(0);
            DepartmentPerformanceDto d = new DepartmentPerformanceDto();
            d.setDepartmentId(first.getDepartmentId());
            d.setDepartmentName(first.getDepartmentName() != null ? first.getDepartmentName() : "Unassigned");
            d.setBranchId(first.getBranchId());
            d.setBranchName(first.getBranchName());
            d.setMemberCount(group.size());

            int evalCnt = 0;
            long eligible = 0, completed = 0, overdue = 0, onTime = 0, withDue = 0;
            double progWeighted = 0.0;
            long progWeight = 0;
            double scoreSum = 0.0;
            int scoreCnt = 0;

            for (TaskPerformanceSummaryDto s : group) {
                if (s.isHasEvaluationData()) evalCnt++;
                eligible += s.getEligibleTasks();
                completed += s.getCompletedTasks();
                overdue += s.getOverdueTasks();
                onTime += s.getOnTimeCompletedTasks();
                withDue += s.getCompletedWithValidDueDate();
                if (s.getEligibleTasks() > 0 && s.getAvgApprovedProgress() != null) {
                    progWeighted += s.getAvgApprovedProgress() * s.getEligibleTasks();
                    progWeight += s.getEligibleTasks();
                }
                if (s.getCompositeScore() != null) {
                    scoreSum += s.getCompositeScore();
                    scoreCnt++;
                }
            }
            d.setEvaluatedMembersCount(evalCnt);
            d.setEligibleTasks(eligible);
            d.setCompletedTasks(completed);
            d.setOverdueTasks(overdue);
            d.setCompletionRate(eligible > 0 ? round2((completed * 100.0) / eligible) : null);
            d.setOnTimeDeliveryRate(withDue > 0 ? round2((onTime * 100.0) / withDue) : null);
            d.setAvgApprovedProgress(progWeight > 0 ? round2(progWeighted / progWeight) : null);
            d.setAvgCompositeScore(scoreCnt > 0 ? round2(scoreSum / scoreCnt) : null);
            rows.add(d);
        }
        rows.sort(Comparator.comparing(DepartmentPerformanceDto::getEligibleTasks).reversed()
                .thenComparing(DepartmentPerformanceDto::getDepartmentName, String.CASE_INSENSITIVE_ORDER));
        return rows;
    }

    private String csv(String v) {
        if (v == null) return "";
        return "\"" + v.replace("\"", "\"\"") + "\"";
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
