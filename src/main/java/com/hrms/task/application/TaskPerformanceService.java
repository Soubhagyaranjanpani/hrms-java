package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.task.domain.*;
import com.hrms.task.dto.ManagerPerformanceDto;
import com.hrms.task.dto.PerformancePolicyDto;
import com.hrms.task.dto.PerformanceResponse;
import com.hrms.task.dto.TaskPerformanceSummaryDto;
import com.hrms.task.infrastructure.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Authoritative Task-to-Performance Calculation Engine.
 * Connects tasks, assignments, subtasks, daily reports, quality reviews,
 * and attendance/leave working-day rules directly to Performance Management.
 */
@Service
public class TaskPerformanceService {

    private static final DateTimeFormatter MONTH_LABEL = DateTimeFormatter.ofPattern("MMM yy", Locale.ENGLISH);

    private final EmployeeRepository employeeRepo;
    private final TaskRepository taskRepo;
    private final TaskAssignmentRepository assignmentRepo;
    private final TaskSubmissionRepository submissionRepo;
    private final PerformanceReviewRepository reviewRepo;
    private final PerformanceScoringPolicyRepository policyRepo;
    private final PerformanceTaskContributionRepository contributionRepo;
    private final TaskCalendarPolicyService calendarPolicyService;

    @Autowired
    public TaskPerformanceService(
            EmployeeRepository employeeRepo,
            TaskRepository taskRepo,
            TaskAssignmentRepository assignmentRepo,
            TaskSubmissionRepository submissionRepo,
            PerformanceReviewRepository reviewRepo,
            PerformanceScoringPolicyRepository policyRepo,
            PerformanceTaskContributionRepository contributionRepo,
            TaskCalendarPolicyService calendarPolicyService) {
        this.employeeRepo = employeeRepo;
        this.taskRepo = taskRepo;
        this.assignmentRepo = assignmentRepo;
        this.submissionRepo = submissionRepo;
        this.reviewRepo = reviewRepo;
        this.policyRepo = policyRepo;
        this.contributionRepo = contributionRepo;
        this.calendarPolicyService = calendarPolicyService;
    }

    @Transactional(readOnly = true)
    public PerformancePolicyDto getCurrentPolicy() {
        PerformanceScoringPolicy policy = resolveActiveOrDraftPolicy();
        return toPolicyDto(policy);
    }

    @Transactional
    public PerformancePolicyDto saveOrUpdatePolicy(PerformancePolicyDto req, Employee actor, boolean activateOfficial) {
        if (req == null) {
            throw new IllegalArgumentException("Policy payload is required");
        }
        BigDecimal w1 = nvl(req.getWeightTaskCompletion(), new BigDecimal("35.00"));
        BigDecimal w2 = nvl(req.getWeightOnTimeDelivery(), new BigDecimal("25.00"));
        BigDecimal w3 = nvl(req.getWeightManagerQuality(), new BigDecimal("20.00"));
        BigDecimal w4 = nvl(req.getWeightReportingConsistency(), new BigDecimal("10.00"));
        BigDecimal w5 = nvl(req.getWeightApprovedProgress(), new BigDecimal("10.00"));
        BigDecimal sum = w1.add(w2).add(w3).add(w4).add(w5);
        if (sum.compareTo(new BigDecimal("100.00")) != 0) {
            throw new IllegalArgumentException("Scoring policy weights must sum to exactly 100.00 (got " + sum + ")");
        }

        LocalDateTime now = LocalDateTime.now();
        PerformanceScoringPolicy policy = policyRepo != null
                ? policyRepo.findFirstByOrderByIdAsc().orElseGet(PerformanceScoringPolicy::new)
                : new PerformanceScoringPolicy();
        policy.setName(req.getName() != null && !req.getName().isBlank()
                ? req.getName().trim()
                : "Task-Integrated Performance Scoring Policy");
        policy.setWeightTaskCompletion(w1);
        policy.setWeightOnTimeDelivery(w2);
        policy.setWeightManagerQuality(w3);
        policy.setWeightReportingConsistency(w4);
        policy.setWeightApprovedProgress(w5);
        if (policy.getCreatedAt() == null) {
            policy.setCreatedAt(now);
            policy.setCreatedBy(actor);
        }
        policy.setUpdatedAt(now);
        if (activateOfficial) {
            policy.setStatus("ACTIVE");
            policy.setIsOfficial(true);
            policy.setApprovedBy(actor);
            policy.setApprovedAt(now);
        } else {
            policy.setStatus("DRAFT");
            policy.setIsOfficial(false);
        }
        if (policyRepo != null) {
            policy = policyRepo.save(policy);
        }
        return toPolicyDto(policy);
    }

    @Transactional(readOnly = true)
    public TaskPerformanceSummaryDto calculateEmployeeSummary(Long employeeId, LocalDate periodStart, LocalDate periodEnd) {
        Employee emp = employeeRepo.findById(employeeId)
                .orElseThrow(() -> new IllegalArgumentException("Employee not found: " + employeeId));
        return computeSummary(emp, periodStart, periodEnd);
    }

    @Transactional
    public void recalculateForTask(Task task) {
        if (task == null) return;
        Set<Long> employeeIds = new LinkedHashSet<>();
        if (task.getAssignedTo() != null && task.getAssignedTo().getId() != null) {
            employeeIds.add(task.getAssignedTo().getId());
        }
        if (assignmentRepo != null && task.getId() != null) {
            assignmentRepo.findByTask_IdAndIsActiveTrueOrderByIsPrimaryDescAssignedAtAsc(task.getId())
                    .stream()
                    .map(TaskAssignment::getAssignee)
                    .filter(Objects::nonNull)
                    .map(Employee::getId)
                    .filter(Objects::nonNull)
                    .forEach(employeeIds::add);
        }
        for (Long empId : employeeIds) {
            recalculateForEmployee(empId);
        }
        // Also refresh unfinalized reviews for direct managers of affected employees
        if (employeeRepo != null && !employeeIds.isEmpty()) {
            Set<Long> managerIds = new LinkedHashSet<>();
            for (Long empId : employeeIds) {
                employeeRepo.findById(empId).ifPresent(e -> {
                    if (e.getManager() != null && e.getManager().getId() != null
                            && !employeeIds.contains(e.getManager().getId())) {
                        managerIds.add(e.getManager().getId());
                    }
                });
            }
            for (Long mgrId : managerIds) {
                recalculateForEmployee(mgrId);
            }
        }
    }

    @Transactional
    public void recalculateForEmployee(Long employeeId) {
        if (employeeId == null || reviewRepo == null) return;
        List<PerformanceReview> reviews = reviewRepo.findActiveByEmployeeId(employeeId);
        if (reviews == null || reviews.isEmpty()) return;

        Employee emp = employeeRepo.findById(employeeId).orElse(null);
        if (emp == null) return;

        for (PerformanceReview review : reviews) {
            // Preserve finalized historical appraisal periods unless explicitly corrected
            if (Boolean.TRUE.equals(review.getIsFinalized())) {
                continue;
            }
            TaskPerformanceSummaryDto summary = computeSummary(emp, review.getPeriodStart(), review.getPeriodEnd());
            applySummaryToReview(review, summary, null, false);
            PerformanceReview saved = reviewRepo.save(review);
            syncTaskContributions(saved, emp, summary);
        }
    }

    @Transactional
    public PerformanceReview syncReviewFromTasks(PerformanceReview review, Employee emp, Employee actor, boolean finalize) {
        TaskPerformanceSummaryDto summary = computeSummary(emp, review.getPeriodStart(), review.getPeriodEnd());
        applySummaryToReview(review, summary, actor, finalize);
        PerformanceReview saved = reviewRepo.save(review);
        syncTaskContributions(saved, emp, summary);
        return saved;
    }

    public TaskPerformanceSummaryDto computeSummary(Employee emp, LocalDate periodStart, LocalDate periodEnd) {
        PerformanceScoringPolicy policy = resolveActiveOrDraftPolicy();
        List<TaskAssignment> assignments = (assignmentRepo != null && emp.getId() != null)
                ? assignmentRepo.findActiveWithTaskByAssigneeId(emp.getId())
                : List.of();
        List<Task> directTasks = (taskRepo != null && emp.getId() != null)
                ? taskRepo.findByAssignedToAndIsDeletedFalse(emp)
                : List.of();
        List<TaskSubmission> allSubs = (submissionRepo != null && emp.getId() != null)
                ? submissionRepo.findAllActiveBySubmittedById(emp.getId())
                : List.of();
        return computeSummaryFromData(emp, periodStart, periodEnd, policy, assignments, directTasks, allSubs, null);
    }

    /**
     * Batch-computes performance summaries for many employees in O(1) DB queries (eliminating N+1).
     */
    @Transactional(readOnly = true)
    public List<TaskPerformanceSummaryDto> computeBatchSummaries(
            List<Employee> employees, LocalDate periodStart, LocalDate periodEnd) {
        if (employees == null || employees.isEmpty()) return List.of();

        PerformanceScoringPolicy policy = resolveActiveOrDraftPolicy();
        List<Long> ids = employees.stream().map(Employee::getId).filter(Objects::nonNull).distinct().toList();

        Map<Long, List<TaskAssignment>> assignmentsByEmp = new HashMap<>();
        if (assignmentRepo != null && !ids.isEmpty()) {
            List<TaskAssignment> batchAssignments = assignmentRepo.findActiveWithTaskByAssigneeIds(ids);
            if (batchAssignments != null) {
                for (TaskAssignment ta : batchAssignments) {
                    if (ta.getAssignee() != null && ta.getAssignee().getId() != null) {
                        assignmentsByEmp.computeIfAbsent(ta.getAssignee().getId(), k -> new ArrayList<>()).add(ta);
                    }
                }
            }
        }

        Map<Long, List<Task>> directTasksByEmp = new HashMap<>();
        if (taskRepo != null && !ids.isEmpty()) {
            List<Task> batchTasks = taskRepo.findActiveByAssignedToIdIn(ids);
            if (batchTasks != null) {
                for (Task t : batchTasks) {
                    if (t.getAssignedTo() != null && t.getAssignedTo().getId() != null) {
                        directTasksByEmp.computeIfAbsent(t.getAssignedTo().getId(), k -> new ArrayList<>()).add(t);
                    }
                }
            }
        }

        Map<Long, List<TaskSubmission>> subsByEmp = new HashMap<>();
        if (submissionRepo != null && !ids.isEmpty()) {
            List<TaskSubmission> batchSubs = submissionRepo.findAllActiveBySubmittedByIdIn(ids);
            if (batchSubs != null) {
                for (TaskSubmission s : batchSubs) {
                    if (s.getSubmittedBy() != null && s.getSubmittedBy().getId() != null) {
                        subsByEmp.computeIfAbsent(s.getSubmittedBy().getId(), k -> new ArrayList<>()).add(s);
                    }
                }
            }
        }

        // Preload calendar/leave context once for the union date window across all employees
        LocalDate end = periodEnd != null ? minDate(periodEnd, LocalDate.now()) : LocalDate.now();
        LocalDate start = periodStart != null ? periodStart : end.minusDays(180);
        if (start.isAfter(end)) start = end;
        TaskCalendarPolicyService.PreloadedCalendarContext calCtx = calendarPolicyService != null
                ? calendarPolicyService.preloadCalendarContext(ids, start, end)
                : null;

        List<TaskPerformanceSummaryDto> results = new ArrayList<>(employees.size());
        for (Employee emp : employees) {
            results.add(computeSummaryFromData(
                    emp,
                    periodStart,
                    periodEnd,
                    policy,
                    assignmentsByEmp.getOrDefault(emp.getId(), List.of()),
                    directTasksByEmp.getOrDefault(emp.getId(), List.of()),
                    subsByEmp.getOrDefault(emp.getId(), List.of()),
                    calCtx
            ));
        }
        return results;
    }

    /**
     * Computes volume-weighted Manager Performance combining:
     * - Manager's own assigned task completion
     * - Team task completion & deadline compliance (volume-weighted across eligible team tasks)
     * - Team approved progress
     * - Pending review workload & average review turnaround time (hours)
     */
    @Transactional(readOnly = true)
    public List<ManagerPerformanceDto> computeManagerPerformances(
            List<Employee> managers,
            List<Employee> allActiveEmployees,
            LocalDate periodStart,
            LocalDate periodEnd) {
        if (managers == null || managers.isEmpty()) return List.of();

        PerformanceScoringPolicy policy = resolveActiveOrDraftPolicy();

        Map<Long, List<Employee>> teamByManagerId = new HashMap<>();
        if (allActiveEmployees != null) {
            for (Employee e : allActiveEmployees) {
                if (e.getManager() != null && e.getManager().getId() != null) {
                    teamByManagerId.computeIfAbsent(e.getManager().getId(), k -> new ArrayList<>()).add(e);
                }
            }
        }

        // Collect all unique employees needed (managers + their direct reports) for 1 batch load
        LinkedHashMap<Long, Employee> allNeededMap = new LinkedHashMap<>();
        for (Employee m : managers) {
            if (m.getId() != null) allNeededMap.putIfAbsent(m.getId(), m);
            for (Employee rep : teamByManagerId.getOrDefault(m.getId(), List.of())) {
                if (rep.getId() != null) allNeededMap.putIfAbsent(rep.getId(), rep);
            }
        }

        List<Employee> allNeeded = new ArrayList<>(allNeededMap.values());
        Map<Long, TaskPerformanceSummaryDto> summaryByEmpId = new HashMap<>();
        for (TaskPerformanceSummaryDto s : computeBatchSummaries(allNeeded, periodStart, periodEnd)) {
            if (s.getEmployeeId() != null) {
                summaryByEmpId.put(s.getEmployeeId(), s);
            }
        }

        // Batch-load submissions for direct reports to compute review turnaround & pending workload accurately
        Set<Long> allTeamEmpIds = new HashSet<>();
        for (Employee m : managers) {
            for (Employee rep : teamByManagerId.getOrDefault(m.getId(), List.of())) {
                if (rep.getId() != null) allTeamEmpIds.add(rep.getId());
            }
        }
        Map<Long, List<TaskSubmission>> subsByTeamEmp = new HashMap<>();
        if (submissionRepo != null && !allTeamEmpIds.isEmpty()) {
            List<TaskSubmission> teamSubs = submissionRepo.findAllActiveBySubmittedByIdIn(allTeamEmpIds);
            if (teamSubs != null) {
                for (TaskSubmission s : teamSubs) {
                    if (Boolean.TRUE.equals(s.getIsDraft())) continue;
                    if (!isSubmissionInPeriod(s, periodStart, periodEnd)) continue;
                    if (s.getSubmittedBy() != null && s.getSubmittedBy().getId() != null) {
                        subsByTeamEmp.computeIfAbsent(s.getSubmittedBy().getId(), k -> new ArrayList<>()).add(s);
                    }
                }
            }
        }

        List<ManagerPerformanceDto> result = new ArrayList<>(managers.size());
        for (Employee mgr : managers) {
            ManagerPerformanceDto dto = new ManagerPerformanceDto();
            dto.setManagerId(mgr.getId());
            dto.setManagerCode(mgr.getEmployeeCode());
            dto.setManagerName(mgr.getFullName());
            if (mgr.getDepartment() != null) {
                dto.setDepartmentId(mgr.getDepartment().getId());
                dto.setDepartmentName(mgr.getDepartment().getName());
            }
            if (mgr.getBranch() != null) {
                dto.setBranchId(mgr.getBranch().getId());
                dto.setBranchName(mgr.getBranch().getName());
            }

            List<Employee> team = teamByManagerId.getOrDefault(mgr.getId(), List.of());
            dto.setTeamSize(team.size());

            TaskPerformanceSummaryDto own = summaryByEmpId.get(mgr.getId());
            int ownAssigned = own != null ? own.getTotalAssignedTasks() : 0;
            int ownEligible = own != null ? own.getEligibleTasks() : 0;
            int ownCompleted = own != null ? own.getCompletedTasks() : 0;
            dto.setOwnAssignedTasks(ownAssigned);
            dto.setOwnEligibleTasks(ownEligible);
            dto.setOwnCompletedTasks(ownCompleted);
            dto.setOwnCompletionRate(own != null ? own.getTaskCompletionRate() : null);
            dto.setOwnAvgApprovedProgress(own != null ? own.getAvgApprovedProgress() : null);

            int teamTotal = 0, teamEligible = 0, teamCompleted = 0, teamOverdue = 0;
            int teamOnTime = 0, teamLate = 0;
            double teamProgressWeightedSum = 0.0;
            int teamProgressWeight = 0;

            int pendingSubs = 0;
            int reviewedCount = 0;
            double turnaroundHoursSum = 0.0;

            for (Employee rep : team) {
                TaskPerformanceSummaryDto repSum = summaryByEmpId.get(rep.getId());
                if (repSum != null) {
                    teamTotal += repSum.getTotalAssignedTasks();
                    teamEligible += repSum.getEligibleTasks();
                    teamCompleted += repSum.getCompletedTasks();
                    teamOverdue += repSum.getOverdueTasks();
                    teamOnTime += repSum.getOnTimeCompletedTasks();
                    teamLate += repSum.getLateCompletedTasks();
                    if (repSum.getEligibleTasks() > 0 && repSum.getAvgApprovedProgress() != null) {
                        teamProgressWeightedSum += repSum.getAvgApprovedProgress() * repSum.getEligibleTasks();
                        teamProgressWeight += repSum.getEligibleTasks();
                    }
                }
                for (TaskSubmission s : subsByTeamEmp.getOrDefault(rep.getId(), List.of())) {
                    if (s.getStatus() == SubmissionStatus.SUBMITTED) {
                        pendingSubs++;
                    } else if (s.getStatus() == SubmissionStatus.APPROVED || s.getStatus() == SubmissionStatus.REJECTED) {
                        reviewedCount++;
                        if (s.getSubmittedAt() != null && s.getReviewedAt() != null && !s.getReviewedAt().isBefore(s.getSubmittedAt())) {
                            long mins = java.time.Duration.between(s.getSubmittedAt(), s.getReviewedAt()).toMinutes();
                            turnaroundHoursSum += (mins / 60.0);
                        }
                    }
                }
            }

            // Also count team tasks sitting in IN_REVIEW / CHANGE_REQUESTED status
            int tasksInReview = 0;
            for (Employee rep : team) {
                TaskPerformanceSummaryDto repSum = summaryByEmpId.get(rep.getId());
                if (repSum != null && repSum.getTaskContributions() != null) {
                    for (PerformanceResponse.TaskContributionItem tc : repSum.getTaskContributions()) {
                        if ("IN_REVIEW".equals(tc.getTaskStatus()) || "CHANGE_REQUESTED".equals(tc.getTaskStatus())) {
                            tasksInReview++;
                        }
                    }
                }
            }

            dto.setTeamTotalTasks(teamTotal);
            dto.setTeamEligibleTasks(teamEligible);
            dto.setTeamCompletedTasks(teamCompleted);
            dto.setTeamOverdueTasks(teamOverdue);
            dto.setTeamOnTimeCompletedTasks(teamOnTime);
            dto.setTeamLateCompletedTasks(teamLate);

            if (teamEligible > 0) {
                dto.setTeamCompletionRate(round2((teamCompleted * 100.0) / teamEligible));
            }
            if (teamOnTime + teamLate > 0) {
                dto.setTeamDeadlineComplianceRate(round2((teamOnTime * 100.0) / (teamOnTime + teamLate)));
            }
            if (teamProgressWeight > 0) {
                dto.setTeamAvgApprovedProgress(round2(teamProgressWeightedSum / teamProgressWeight));
            }

            int totalPendingWorkload = pendingSubs + tasksInReview;
            dto.setPendingReviewWorkload(totalPendingWorkload);
            dto.setReviewedSubmissionsCount(reviewedCount);
            if (reviewedCount > 0) {
                dto.setAvgReviewTurnaroundHours(round2(turnaroundHoursSum / reviewedCount));
            }

            boolean hasData = ownEligible > 0 || teamEligible > 0 || reviewedCount > 0 || totalPendingWorkload > 0;
            dto.setHasEvaluationData(hasData);

            if (!hasData) {
                dto.setCalculationStatus("NO_EVALUATION_DATA");
                result.add(dto);
                continue;
            }

            // Volume-weighted Manager Composite Score using active policy weights normalized across available signals
            double wSum = 0.0;
            double availWeight = 0.0;
            if (dto.getTeamCompletionRate() != null) {
                double w = policy.getWeightTaskCompletion().doubleValue();
                wSum += dto.getTeamCompletionRate() * w;
                availWeight += w;
            }
            if (dto.getTeamDeadlineComplianceRate() != null) {
                double w = policy.getWeightOnTimeDelivery().doubleValue();
                wSum += dto.getTeamDeadlineComplianceRate() * w;
                availWeight += w;
            }
            if (dto.getOwnCompletionRate() != null || dto.getOwnAvgApprovedProgress() != null) {
                double ownScore = dto.getOwnCompletionRate() != null && dto.getOwnAvgApprovedProgress() != null
                        ? (dto.getOwnCompletionRate() * 0.6 + dto.getOwnAvgApprovedProgress() * 0.4)
                        : (dto.getOwnCompletionRate() != null ? dto.getOwnCompletionRate() : dto.getOwnAvgApprovedProgress());
                double w = policy.getWeightManagerQuality().doubleValue();
                wSum += ownScore * w;
                availWeight += w;
            }
            if (reviewedCount > 0 || totalPendingWorkload > 0) {
                double backlogRatio = (reviewedCount + totalPendingWorkload) > 0
                        ? (reviewedCount * 100.0) / (reviewedCount + totalPendingWorkload)
                        : 100.0;
                double turnaroundScore = dto.getAvgReviewTurnaroundHours() != null
                        ? computeTurnaroundScore(dto.getAvgReviewTurnaroundHours())
                        : backlogRatio;
                double reviewResp = reviewedCount > 0 ? (turnaroundScore * 0.6 + backlogRatio * 0.4) : backlogRatio;
                double w = policy.getWeightReportingConsistency().doubleValue();
                wSum += reviewResp * w;
                availWeight += w;
            }
            if (dto.getTeamAvgApprovedProgress() != null) {
                double w = policy.getWeightApprovedProgress().doubleValue();
                wSum += dto.getTeamAvgApprovedProgress() * w;
                availWeight += w;
            }

            if (availWeight > 0) {
                double composite = Math.max(0.0, Math.min(100.0, wSum / availWeight));
                dto.setCompositeScore(round2(composite));
                dto.setDerivedRatingOutOf5(round2(1.0 + (composite / 100.0) * 4.0));
            }
            dto.setCalculationStatus(Boolean.TRUE.equals(policy.getIsOfficial()) ? "OFFICIAL_POLICY" : "CALCULATED_DRAFT");
            result.add(dto);
        }
        return result;
    }

    private double computeTurnaroundScore(double avgHours) {
        if (avgHours <= 24.0) return 100.0;
        if (avgHours <= 48.0) return 100.0 - ((avgHours - 24.0) / 24.0) * 25.0;
        if (avgHours <= 72.0) return 75.0 - ((avgHours - 48.0) / 24.0) * 25.0;
        return Math.max(20.0, 50.0 - (avgHours - 72.0) * 0.5);
    }

    private TaskPerformanceSummaryDto computeSummaryFromData(
            Employee emp,
            LocalDate periodStart,
            LocalDate periodEnd,
            PerformanceScoringPolicy policy,
            List<TaskAssignment> preloadedAssignments,
            List<Task> preloadedDirectTasks,
            List<TaskSubmission> preloadedSubmissions,
            TaskCalendarPolicyService.PreloadedCalendarContext calCtx) {
        TaskPerformanceSummaryDto dto = new TaskPerformanceSummaryDto();
        dto.setEmployeeId(emp.getId());
        dto.setEmployeeCode(emp.getEmployeeCode());
        dto.setEmployeeName(emp.getFullName());
        dto.setRoleName(emp.getRole() != null ? emp.getRole().getName() : null);
        if (emp.getDepartment() != null) {
            dto.setDepartmentId(emp.getDepartment().getId());
            dto.setDepartmentName(emp.getDepartment().getName());
        }
        if (emp.getBranch() != null) {
            dto.setBranchId(emp.getBranch().getId());
            dto.setBranchName(emp.getBranch().getName());
        }
        dto.setPeriodStart(periodStart);
        dto.setPeriodEnd(periodEnd);

        dto.setPolicy(toPolicyDto(policy));

        // 1. Gather unique active assignments for this employee (excluding deleted & archived tasks)
        Map<Long, TaskAssignment> assignmentsByTaskId = new LinkedHashMap<>();
        if (preloadedAssignments != null) {
            for (TaskAssignment ta : preloadedAssignments) {
                if (ta.getTask() != null && ta.getTask().getId() != null
                        && !Boolean.TRUE.equals(ta.getTask().getIsDeleted())
                        && !Boolean.TRUE.equals(ta.getTask().getIsArchived())) {
                    assignmentsByTaskId.putIfAbsent(ta.getTask().getId(), ta);
                }
            }
        }
        // Fallback for legacy tasks assigned directly on tasks.assigned_to_id without TaskAssignment row
        if (preloadedDirectTasks != null) {
            for (Task t : preloadedDirectTasks) {
                if (t.getId() != null
                        && !Boolean.TRUE.equals(t.getIsDeleted())
                        && !Boolean.TRUE.equals(t.getIsArchived())
                        && !assignmentsByTaskId.containsKey(t.getId())) {
                    TaskAssignment synthetic = new TaskAssignment();
                    synthetic.setTask(t);
                    synthetic.setAssignee(emp);
                    synthetic.setApprovedProgress(t.getApprovedProgress() != null ? t.getApprovedProgress()
                            : (t.getProgress() != null ? t.getProgress() : 0));
                    synthetic.setReportedProgress(t.getReportedProgress() != null ? t.getReportedProgress() : synthetic.getApprovedProgress());
                    synthetic.setProgressPercent(synthetic.getApprovedProgress());
                    synthetic.setAllocationWeight(new BigDecimal("100.00"));
                    synthetic.setAssignedAt(t.getCreatedAt() != null ? t.getCreatedAt() : LocalDateTime.now());
                    assignmentsByTaskId.put(t.getId(), synthetic);
                }
            }
        }

        // Filter by period if specified
        List<TaskAssignment> periodAssignments = assignmentsByTaskId.values().stream()
                .filter(ta -> isTaskInPeriod(ta.getTask(), ta, periodStart, periodEnd))
                .toList();

        // Exclude drafts from assigned count unless needed, and identify parent tasks whose subtasks are also assigned to this same employee to avoid double-counting
        Set<Long> assignedParentIdsWithOwnSubtasks = periodAssignments.stream()
                .map(TaskAssignment::getTask)
                .filter(t -> t != null && t.getParentTask() != null && t.getParentTask().getId() != null)
                .filter(t -> t.getStatus() == null || !t.getStatus().isTerminalExcludedFromEligibility())
                .map(t -> t.getParentTask().getId())
                .collect(Collectors.toSet());

        List<TaskAssignment> nonDraftAssignments = periodAssignments.stream()
                .filter(ta -> ta.getTask() != null && ta.getTask().getStatus() != TaskStatus.DRAFT)
                .filter(ta -> !assignedParentIdsWithOwnSubtasks.contains(ta.getTask().getId()))
                .toList();

        List<TaskAssignment> eligible = nonDraftAssignments.stream()
                .filter(ta -> ta.getTask().getStatus() == null || !ta.getTask().getStatus().isTerminalExcludedFromEligibility())
                .toList();

        dto.setTotalAssignedTasks(nonDraftAssignments.size());
        dto.setEligibleTasks(eligible.size());

        // 2. Gather submissions for this employee
        List<TaskSubmission> allSubs = preloadedSubmissions != null ? preloadedSubmissions : List.of();
        List<TaskSubmission> periodSubs = allSubs.stream()
                .filter(s -> !Boolean.TRUE.equals(s.getIsDraft()))
                .filter(s -> isSubmissionInPeriod(s, periodStart, periodEnd))
                .toList();

        Map<Long, List<TaskSubmission>> subsByTaskId = periodSubs.stream()
                .filter(s -> s.getTask() != null && s.getTask().getId() != null)
                .collect(Collectors.groupingBy(s -> s.getTask().getId()));

        LocalDateTime now = LocalDateTime.now();
        int completed = 0;
        int pending = 0;
        int overdue = 0;
        int onTime = 0;
        int late = 0;
        double weightedProgressSum = 0.0;
        double totalAllocationWeight = 0.0;
        double totalEstimatedHours = 0.0;

        List<PerformanceResponse.TaskContributionItem> contributions = new ArrayList<>();

        for (TaskAssignment ta : eligible) {
            Task t = ta.getTask();
            TaskStatus st = t.getStatus() != null ? t.getStatus() : TaskStatus.PENDING_APPROVAL;
            double weight = ta.getAllocationWeight() != null && ta.getAllocationWeight().doubleValue() > 0
                    ? ta.getAllocationWeight().doubleValue()
                    : 100.0;
            double shareRatio = Math.min(1.0, weight / 100.0);

            int approvedProg = st == TaskStatus.COMPLETED ? 100
                    : (ta.getApprovedProgress() != null ? ta.getApprovedProgress()
                    : (t.getApprovedProgress() != null ? t.getApprovedProgress() : 0));

            weightedProgressSum += approvedProg * weight;
            totalAllocationWeight += weight;

            if (t.getEstimatedHours() != null && t.getEstimatedHours() > 0) {
                totalEstimatedHours += t.getEstimatedHours() * shareRatio;
            }

            Boolean completedOnTimeFlag = null;
            boolean completedLateFlag = false;
            if (st == TaskStatus.COMPLETED) {
                completed++;
                if (t.getDueDate() != null && t.getCompletedAt() != null) {
                    if (!t.getCompletedAt().isAfter(t.getDueDate())) {
                        onTime++;
                        completedOnTimeFlag = true;
                    } else {
                        late++;
                        completedOnTimeFlag = false;
                        completedLateFlag = true;
                    }
                }
            } else {
                pending++;
                if (t.getDueDate() != null && t.getDueDate().isBefore(now)) {
                    overdue++;
                }
            }

            List<TaskSubmission> taskSubs = subsByTaskId.getOrDefault(t.getId(), List.of());
            double taskActualHours = computeDeduplicatedHours(taskSubs);
            int taskApprovedReports = countDeduplicatedDailyOutcome(taskSubs, SubmissionStatus.APPROVED);
            int taskRejectedReports = (int) taskSubs.stream().filter(s -> s.getStatus() == SubmissionStatus.REJECTED).count();
            Double taskAvgQuality = averageQualityScore(taskSubs);

            PerformanceResponse.TaskContributionItem item = new PerformanceResponse.TaskContributionItem();
            item.setTaskId(t.getId());
            item.setTaskCode(t.getTaskCode() != null ? t.getTaskCode() : String.format("TSK-%04d", t.getId()));
            item.setTaskTitle(t.getTitle());
            item.setTaskStatus(st.name());
            item.setApprovedProgress(approvedProg);
            item.setAllocationWeight(round2(weight));
            item.setCompletedOnTime(completedOnTimeFlag);
            item.setCompletedLate(completedLateFlag);
            item.setDueDate(t.getDueDate());
            item.setCompletedAt(t.getCompletedAt());
            item.setActualHours(round2(taskActualHours));
            item.setEstimatedHours(round2(t.getEstimatedHours() != null ? t.getEstimatedHours() * shareRatio : 0.0));
            item.setApprovedReportsCount(taskApprovedReports);
            item.setRejectedReportsCount(taskRejectedReports);
            item.setAvgQualityScore(taskAvgQuality);
            contributions.add(item);
        }

        dto.setCompletedTasks(completed);
        dto.setPendingTasks(pending);
        dto.setOverdueTasks(overdue);
        dto.setOnTimeCompletedTasks(onTime);
        dto.setLateCompletedTasks(late);
        dto.setCompletedWithValidDueDate(onTime + late);
        dto.setTaskContributions(contributions);

        if (eligible.size() > 0) {
            dto.setTaskCompletionRate(round2((completed * 100.0) / eligible.size()));
            dto.setAvgApprovedProgress(totalAllocationWeight > 0 ? round2(weightedProgressSum / totalAllocationWeight) : 0.0);
        }
        if (onTime + late > 0) {
            dto.setOnTimeDeliveryRate(round2((onTime * 100.0) / (onTime + late)));
        }

        // 3. Daily reports & quality metrics (avoiding double counting revisions!)
        List<TaskSubmission> dailyOnlySubs = periodSubs.stream()
                .filter(s -> !Boolean.TRUE.equals(s.getFinalSubmission()))
                .toList();

        // Group daily reports by (taskId, workDate) to count unique daily threads once
        Map<String, List<TaskSubmission>> threads = dailyOnlySubs.stream()
                .collect(Collectors.groupingBy(s -> {
                    Long tid = s.getTask() != null ? s.getTask().getId() : 0L;
                    LocalDate wd = s.getWorkDate() != null ? s.getWorkDate() : s.getSubmissionDate();
                    return tid + "#" + (wd != null ? wd : "NA");
                }));

        int dailySubmitted = threads.size();
        int dailyApproved = 0;
        int dailyRejected = 0;
        int pendingReviews = 0;
        for (List<TaskSubmission> thread : threads.values()) {
            boolean hasApproved = thread.stream().anyMatch(s -> s.getStatus() == SubmissionStatus.APPROVED);
            boolean hasSubmitted = thread.stream().anyMatch(s -> s.getStatus() == SubmissionStatus.SUBMITTED);
            if (hasApproved) {
                dailyApproved++;
            } else if (hasSubmitted) {
                pendingReviews++;
            } else {
                dailyRejected++;
            }
        }
        int revisionRequests = (int) periodSubs.stream()
                .filter(s -> s.getStatus() == SubmissionStatus.REJECTED)
                .count();
        int reviewedReports = dailyApproved + dailyRejected;

        dto.setDailyReportsSubmitted(dailySubmitted);
        dto.setDailyReportsApproved(dailyApproved);
        dto.setDailyReportsRejected(dailyRejected);
        dto.setReviewedReports(reviewedReports);
        dto.setPendingReportReviews(pendingReviews);
        dto.setRevisionRequestsCount(revisionRequests);
        if (reviewedReports > 0) {
            dto.setReportApprovalRate(round2((dailyApproved * 100.0) / reviewedReports));
        }

        // Quality score across all approved/reviewed submissions
        Double avgQuality = averageQualityScore(periodSubs);
        if (avgQuality != null) {
            dto.setManagerQualityRating(round2(avgQuality)); // 1.0 - 3.0
            dto.setManagerQualityRatingOutOf5(round2(1.0 + (avgQuality - 1.0) * 2.0));
        }

        // Actual hours across deduplicated submissions
        double totalActualHours = 0.0;
        for (List<TaskSubmission> taskSubs : subsByTaskId.values()) {
            totalActualHours += computeDeduplicatedHours(taskSubs);
        }
        dto.setActualHours(round2(totalActualHours));
        dto.setEstimatedHours(round2(totalEstimatedHours));

        // 4. Reporting consistency using Attendance/Leave/Holiday working-day rules (Phase 8)
        LocalDate consistencyStart = periodStart != null ? periodStart : resolveEarliestActivityDate(eligible, periodSubs);
        LocalDate consistencyEnd = periodEnd != null ? minDate(periodEnd, LocalDate.now()) : LocalDate.now();
        if (consistencyStart != null && !consistencyStart.isAfter(consistencyEnd) && !eligible.isEmpty()) {
            TaskCalendarPolicyService.WorkingDayBreakdown wdb = calendarPolicyService != null
                    ? (calCtx != null
                            ? calendarPolicyService.evaluateWorkingDays(emp, consistencyStart, consistencyEnd, calCtx)
                            : calendarPolicyService.evaluateWorkingDays(emp, consistencyStart, consistencyEnd))
                    : new TaskCalendarPolicyService.WorkingDayBreakdown(0, 0, 0, Set.of());

            // Count distinct working days where employee actually submitted a non-draft daily report
            Set<LocalDate> reportedWorkingDays = dailyOnlySubs.stream()
                    .map(s -> s.getWorkDate() != null ? s.getWorkDate() : s.getSubmissionDate())
                    .filter(Objects::nonNull)
                    .filter(d -> !d.isBefore(consistencyStart) && !d.isAfter(consistencyEnd))
                    .filter(d -> !wdb.nonWorkingDates().contains(d))
                    .collect(Collectors.toSet());

            dto.setExpectedWorkingDays(wdb.expectedWorkingDays());
            dto.setActiveReportedDays(reportedWorkingDays.size());
            dto.setApprovedLeaveDaysExcluded(wdb.approvedLeaveDaysExcluded());
            dto.setHolidayOrWeeklyOffDaysExcluded(wdb.holidayOrWeeklyOffDaysExcluded());

            if (wdb.expectedWorkingDays() > 0) {
                dto.setReportingConsistencyRate(round2(Math.min(100.0,
                        (reportedWorkingDays.size() * 100.0) / wdb.expectedWorkingDays())));
            }
        }

        // 5. Recent manager feedback items
        List<TaskPerformanceSummaryDto.FeedbackItem> feedbacks = periodSubs.stream()
                .filter(s -> s.getReviewedAt() != null && s.getReviewComment() != null && !s.getReviewComment().isBlank())
                .sorted(Comparator.comparing(TaskSubmission::getReviewedAt).reversed())
                .limit(10)
                .map(s -> {
                    TaskPerformanceSummaryDto.FeedbackItem fi = new TaskPerformanceSummaryDto.FeedbackItem();
                    fi.setSubmissionId(s.getId());
                    if (s.getTask() != null) {
                        fi.setTaskId(s.getTask().getId());
                        fi.setTaskCode(s.getTask().getTaskCode() != null ? s.getTask().getTaskCode()
                                : String.format("TSK-%04d", s.getTask().getId()));
                        fi.setTaskTitle(s.getTask().getTitle());
                    }
                    fi.setReviewerName(s.getReviewedBy() != null ? s.getReviewedBy().getFullName() : "Manager");
                    fi.setQualityRating(s.getQualityRating());
                    fi.setFeedback(s.getReviewComment());
                    fi.setReviewedAt(s.getReviewedAt().toString());
                    return fi;
                })
                .toList();
        dto.setRecentFeedback(feedbacks);

        // 6. Monthly performance trend (last 6 months or period months with real data)
        dto.setMonthlyTrend(buildMonthlyTrend(eligible, dailyOnlySubs, periodStart, periodEnd));

        // 7. Composite Score & Evaluation Data Check
        boolean hasData = eligible.size() > 0 || dailySubmitted > 0 || reviewedReports > 0;
        dto.setHasEvaluationData(hasData);

        if (!hasData) {
            dto.setCalculationStatus("NO_EVALUATION_DATA");
            dto.setCompositeScore(null);
            dto.setDerivedRatingOutOf5(null);
            return dto;
        }

        Double qualityPct = avgQuality != null ? round2((avgQuality / 3.0) * 100.0) : null;
        double weightedScoreSum = 0.0;
        double availableWeightSum = 0.0;

        if (dto.getTaskCompletionRate() != null) {
            double w = policy.getWeightTaskCompletion().doubleValue();
            weightedScoreSum += dto.getTaskCompletionRate() * w;
            availableWeightSum += w;
        }
        if (dto.getOnTimeDeliveryRate() != null) {
            double w = policy.getWeightOnTimeDelivery().doubleValue();
            weightedScoreSum += dto.getOnTimeDeliveryRate() * w;
            availableWeightSum += w;
        }
        if (qualityPct != null) {
            double w = policy.getWeightManagerQuality().doubleValue();
            weightedScoreSum += qualityPct * w;
            availableWeightSum += w;
        }
        if (dto.getReportingConsistencyRate() != null) {
            double w = policy.getWeightReportingConsistency().doubleValue();
            weightedScoreSum += dto.getReportingConsistencyRate() * w;
            availableWeightSum += w;
        }
        if (dto.getAvgApprovedProgress() != null) {
            double w = policy.getWeightApprovedProgress().doubleValue();
            weightedScoreSum += dto.getAvgApprovedProgress() * w;
            availableWeightSum += w;
        }

        if (availableWeightSum > 0) {
            double composite = Math.max(0.0, Math.min(100.0, weightedScoreSum / availableWeightSum));
            dto.setCompositeScore(round2(composite));
            // Scale 0-100% -> 1.0-5.0 linearly (0% -> 1.0, 100% -> 5.0)
            dto.setDerivedRatingOutOf5(round2(1.0 + (composite / 100.0) * 4.0));
        }

        dto.setCalculationStatus(Boolean.TRUE.equals(policy.getIsOfficial()) ? "OFFICIAL_POLICY" : "CALCULATED_DRAFT");
        return dto;
    }

    private void applySummaryToReview(PerformanceReview review, TaskPerformanceSummaryDto summary, Employee actor, boolean finalize) {
        LocalDateTime now = LocalDateTime.now();
        if (policyRepo != null && summary.getPolicy() != null && summary.getPolicy().getId() != null) {
            policyRepo.findById(summary.getPolicy().getId()).ifPresent(review::setScoringPolicy);
        }
        review.setTotalAssignedTasks(summary.getTotalAssignedTasks());
        review.setEligibleTasks(summary.getEligibleTasks());
        review.setCompletedTasks(summary.getCompletedTasks());
        review.setPendingTasks(summary.getPendingTasks());
        review.setOverdueTasks(summary.getOverdueTasks());
        review.setOnTimeCompletedTasks(summary.getOnTimeCompletedTasks());
        review.setLateCompletedTasks(summary.getLateCompletedTasks());
        review.setTaskCompletionRate(toBd(summary.getTaskCompletionRate()));
        review.setOnTimeDeliveryRate(toBd(summary.getOnTimeDeliveryRate()));
        review.setAvgApprovedProgress(toBd(summary.getAvgApprovedProgress()));
        review.setReportApprovalRate(toBd(summary.getReportApprovalRate()));
        review.setReportingConsistencyRate(toBd(summary.getReportingConsistencyRate()));
        review.setDailyReportsSubmitted(summary.getDailyReportsSubmitted());
        review.setDailyReportsApproved(summary.getDailyReportsApproved());
        review.setRevisionRequestsCount(summary.getRevisionRequestsCount());
        review.setManagerQualityRating(toBd(summary.getManagerQualityRatingOutOf5()));
        review.setActualHours(BigDecimal.valueOf(summary.getActualHours() != null ? summary.getActualHours() : 0.0));
        review.setEstimatedHours(BigDecimal.valueOf(summary.getEstimatedHours() != null ? summary.getEstimatedHours() : 0.0));
        review.setCompositeScore(toBd(summary.getCompositeScore()));

        // Map task-based goals & rating cleanly when not manually overridden or when recalculating
        if (summary.isHasEvaluationData()) {
            review.setTotalGoals(summary.getEligibleTasks());
            review.setAchievedGoals(summary.getCompletedTasks());
            if (summary.getDerivedRatingOutOf5() != null && (review.getRating() == null || !Boolean.TRUE.equals(review.getIsFinalized()))) {
                review.setRating(summary.getDerivedRatingOutOf5());
            }
            if (summary.getTaskCompletionRate() != null) {
                review.setImprovementPercent(Math.round(summary.getTaskCompletionRate()) + "%");
            }
            review.setStatus(deriveTier(review.getRating()));
            review.setCalculationStatus(finalize ? "FINALIZED" : summary.getCalculationStatus());
        } else {
            review.setTotalGoals(0);
            review.setAchievedGoals(0);
            review.setRating(null);
            review.setStatus("Pending Data");
            review.setCalculationStatus("NO_EVALUATION_DATA");
        }

        if (finalize) {
            review.setIsFinalized(true);
            review.setFinalizedAt(now);
            review.setFinalizedBy(actor);
        }
        review.setUpdatedAt(now);
    }

    private void syncTaskContributions(PerformanceReview review, Employee emp, TaskPerformanceSummaryDto summary) {
        if (contributionRepo == null || review.getId() == null) return;
        contributionRepo.deleteByPerformanceReviewId(review.getId());
        if (summary.getTaskContributions() == null || summary.getTaskContributions().isEmpty()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        List<PerformanceTaskContribution> rows = new ArrayList<>();
        for (PerformanceResponse.TaskContributionItem item : summary.getTaskContributions()) {
            Task task = taskRepo.findById(item.getTaskId()).orElse(null);
            if (task == null) continue;
            PerformanceTaskContribution c = new PerformanceTaskContribution();
            c.setPerformanceReview(review);
            c.setEmployee(emp);
            c.setTask(task);
            if (assignmentRepo != null) {
                assignmentRepo.findFirstByTask_IdAndAssignee_IdAndIsActiveTrueOrderByIsPrimaryDescIdAsc(task.getId(), emp.getId())
                        .ifPresent(c::setAssignment);
            }
            c.setTaskStatus(item.getTaskStatus() != null ? item.getTaskStatus() : "PENDING_APPROVAL");
            c.setApprovedProgress(item.getApprovedProgress() != null ? item.getApprovedProgress() : 0);
            c.setAllocationWeight(BigDecimal.valueOf(item.getAllocationWeight() != null ? item.getAllocationWeight() : 100.0));
            c.setCompletedOnTime(item.getCompletedOnTime());
            c.setCompletedLate(Boolean.TRUE.equals(item.getCompletedLate()));
            c.setDueDate(item.getDueDate());
            c.setCompletedAt(item.getCompletedAt());
            c.setActualHours(BigDecimal.valueOf(item.getActualHours() != null ? item.getActualHours() : 0.0));
            c.setEstimatedHours(BigDecimal.valueOf(item.getEstimatedHours() != null ? item.getEstimatedHours() : 0.0));
            c.setApprovedReportsCount(item.getApprovedReportsCount() != null ? item.getApprovedReportsCount() : 0);
            c.setRejectedReportsCount(item.getRejectedReportsCount() != null ? item.getRejectedReportsCount() : 0);
            c.setAvgQualityScore(toBd(item.getAvgQualityScore()));
            c.setCreatedAt(now);
            c.setUpdatedAt(now);
            rows.add(c);
        }
        if (!rows.isEmpty()) {
            contributionRepo.saveAll(rows);
        }
    }

    private PerformanceScoringPolicy resolveActiveOrDraftPolicy() {
        if (policyRepo != null) {
            Optional<PerformanceScoringPolicy> official = policyRepo.findFirstByIsOfficialTrueAndStatusOrderByIdDesc("ACTIVE");
            if (official.isPresent()) return official.get();
            Optional<PerformanceScoringPolicy> any = policyRepo.findFirstByOrderByIdAsc();
            if (any.isPresent()) return any.get();
        }
        PerformanceScoringPolicy fallback = new PerformanceScoringPolicy();
        fallback.setName("Proposed Task-Integrated Scoring Policy (Draft)");
        fallback.setStatus("DRAFT");
        fallback.setIsOfficial(false);
        return fallback;
    }

    private PerformancePolicyDto toPolicyDto(PerformanceScoringPolicy p) {
        PerformancePolicyDto dto = new PerformancePolicyDto();
        dto.setId(p.getId());
        dto.setName(p.getName());
        dto.setStatus(p.getStatus());
        dto.setIsOfficial(Boolean.TRUE.equals(p.getIsOfficial()));
        dto.setWeightTaskCompletion(p.getWeightTaskCompletion());
        dto.setWeightOnTimeDelivery(p.getWeightOnTimeDelivery());
        dto.setWeightManagerQuality(p.getWeightManagerQuality());
        dto.setWeightReportingConsistency(p.getWeightReportingConsistency());
        dto.setWeightApprovedProgress(p.getWeightApprovedProgress());
        dto.setApprovedAt(p.getApprovedAt());
        return dto;
    }

    private List<TaskPerformanceSummaryDto.MonthlyTrendPoint> buildMonthlyTrend(
            List<TaskAssignment> eligible,
            List<TaskSubmission> dailySubs,
            LocalDate periodStart,
            LocalDate periodEnd) {
        LocalDate end = periodEnd != null ? periodEnd : LocalDate.now();
        LocalDate start = periodStart != null ? periodStart : end.minusMonths(5).withDayOfMonth(1);
        YearMonth startYm = YearMonth.from(start);
        YearMonth endYm = YearMonth.from(end);

        List<TaskPerformanceSummaryDto.MonthlyTrendPoint> points = new ArrayList<>();
        for (YearMonth ym = startYm; !ym.isAfter(endYm); ym = ym.plusMonths(1)) {
            LocalDate mStart = ym.atDay(1);
            LocalDate mEnd = ym.atEndOfMonth();

            List<TaskAssignment> mTasks = eligible.stream()
                    .filter(ta -> isTaskInPeriod(ta.getTask(), ta, mStart, mEnd))
                    .toList();
            List<TaskSubmission> mSubs = dailySubs.stream()
                    .filter(s -> isSubmissionInPeriod(s, mStart, mEnd))
                    .toList();

            int comp = 0, onTime = 0, withDue = 0;
            double progSum = 0.0;
            for (TaskAssignment ta : mTasks) {
                Task t = ta.getTask();
                int ap = t.getStatus() == TaskStatus.COMPLETED ? 100
                        : (ta.getApprovedProgress() != null ? ta.getApprovedProgress() : 0);
                progSum += ap;
                if (t.getStatus() == TaskStatus.COMPLETED) {
                    comp++;
                    if (t.getDueDate() != null && t.getCompletedAt() != null) {
                        withDue++;
                        if (!t.getCompletedAt().isAfter(t.getDueDate())) onTime++;
                    }
                }
            }

            TaskPerformanceSummaryDto.MonthlyTrendPoint pt = new TaskPerformanceSummaryDto.MonthlyTrendPoint();
            pt.setYearMonth(ym.toString());
            pt.setLabel(ym.atDay(1).format(MONTH_LABEL));
            pt.setEligibleTasks(mTasks.size());
            pt.setCompletedTasks(comp);
            pt.setCompletionRate(mTasks.isEmpty() ? null : round2((comp * 100.0) / mTasks.size()));
            pt.setAvgApprovedProgress(mTasks.isEmpty() ? null : round2(progSum / mTasks.size()));
            pt.setOnTimeDeliveryRate(withDue == 0 ? null : round2((onTime * 100.0) / withDue));
            pt.setReportsSubmitted((int) mSubs.stream()
                    .map(s -> (s.getTask() != null ? s.getTask().getId() : 0L) + "#" + (s.getWorkDate() != null ? s.getWorkDate() : s.getSubmissionDate()))
                    .distinct().count());
            pt.setReportsApproved((int) mSubs.stream().filter(s -> s.getStatus() == SubmissionStatus.APPROVED)
                    .map(s -> (s.getTask() != null ? s.getTask().getId() : 0L) + "#" + (s.getWorkDate() != null ? s.getWorkDate() : s.getSubmissionDate()))
                    .distinct().count());
            points.add(pt);
        }
        return points;
    }

    private boolean isTaskInPeriod(Task t, TaskAssignment ta, LocalDate start, LocalDate end) {
        if (t == null) return false;
        if (start == null && end == null) return true;
        LocalDate ref = t.getDueDate() != null ? t.getDueDate().toLocalDate()
                : (t.getCompletedAt() != null ? t.getCompletedAt().toLocalDate()
                : (ta.getAssignedAt() != null ? ta.getAssignedAt().toLocalDate()
                : (t.getCreatedAt() != null ? t.getCreatedAt().toLocalDate() : LocalDate.now())));
        if (start != null && ref.isBefore(start)) return false;
        if (end != null && ref.isAfter(end)) return false;
        return true;
    }

    private boolean isSubmissionInPeriod(TaskSubmission s, LocalDate start, LocalDate end) {
        if (s == null) return false;
        if (start == null && end == null) return true;
        LocalDate d = s.getWorkDate() != null ? s.getWorkDate() : s.getSubmissionDate();
        if (d == null && s.getSubmittedAt() != null) d = s.getSubmittedAt().toLocalDate();
        if (d == null) return true;
        if (start != null && d.isBefore(start)) return false;
        if (end != null && d.isAfter(end)) return false;
        return true;
    }

    private double computeDeduplicatedHours(List<TaskSubmission> taskSubs) {
        if (taskSubs == null || taskSubs.isEmpty()) return 0.0;
        // Daily reports: take latest non-rejected revision per workDate so resubmissions never double count hours
        Map<LocalDate, TaskSubmission> latestDailyByDate = new HashMap<>();
        double finalHours = 0.0;
        for (TaskSubmission s : taskSubs) {
            if (Boolean.TRUE.equals(s.getIsDraft()) || s.getStatus() == SubmissionStatus.REJECTED) continue;
            if (Boolean.TRUE.equals(s.getFinalSubmission())) {
                if (s.getHoursSpent() != null && s.getHoursSpent() > 0) {
                    finalHours += s.getHoursSpent();
                }
                continue;
            }
            LocalDate d = s.getWorkDate() != null ? s.getWorkDate() : s.getSubmissionDate();
            if (d == null) continue;
            TaskSubmission prev = latestDailyByDate.get(d);
            if (prev == null || (s.getRevisionNo() != null && prev.getRevisionNo() != null && s.getRevisionNo() > prev.getRevisionNo())) {
                latestDailyByDate.put(d, s);
            }
        }
        double dailyHours = latestDailyByDate.values().stream()
                .map(TaskSubmission::getHoursSpent)
                .filter(Objects::nonNull)
                .mapToDouble(Double::doubleValue)
                .sum();
        return dailyHours + finalHours;
    }

    private int countDeduplicatedDailyOutcome(List<TaskSubmission> taskSubs, SubmissionStatus status) {
        if (taskSubs == null || taskSubs.isEmpty()) return 0;
        return (int) taskSubs.stream()
                .filter(s -> !Boolean.TRUE.equals(s.getFinalSubmission()))
                .filter(s -> !Boolean.TRUE.equals(s.getIsDraft()))
                .filter(s -> s.getStatus() == status)
                .map(s -> s.getWorkDate() != null ? s.getWorkDate() : s.getSubmissionDate())
                .filter(Objects::nonNull)
                .distinct()
                .count();
    }

    private Double averageQualityScore(List<TaskSubmission> subs) {
        if (subs == null || subs.isEmpty()) return null;
        List<Integer> scores = subs.stream()
                .filter(s -> s.getStatus() == SubmissionStatus.APPROVED)
                .map(this::resolveQualityScore)
                .filter(Objects::nonNull)
                .toList();
        if (scores.isEmpty()) return null;
        return round2(scores.stream().mapToInt(Integer::intValue).average().orElse(0.0));
    }

    private Integer resolveQualityScore(TaskSubmission s) {
        if (s.getQualityScore() != null) return s.getQualityScore();
        if (s.getQualityRating() != null) {
            return switch (s.getQualityRating().trim().toUpperCase(Locale.ROOT)) {
                case "HIGH" -> 3;
                case "MEDIUM" -> 2;
                case "LOW" -> 1;
                default -> null;
            };
        }
        if (s.getReviewComment() != null) {
            String upper = s.getReviewComment().toUpperCase(Locale.ROOT);
            if (upper.startsWith("[RATING:HIGH]")) return 3;
            if (upper.startsWith("[RATING:MEDIUM]")) return 2;
            if (upper.startsWith("[RATING:LOW]")) return 1;
        }
        return null;
    }

    private LocalDate resolveEarliestActivityDate(List<TaskAssignment> eligible, List<TaskSubmission> subs) {
        LocalDate earliest = null;
        for (TaskAssignment ta : eligible) {
            Task t = ta.getTask();
            LocalDate d = t.getStartDate() != null ? t.getStartDate().toLocalDate()
                    : (ta.getAssignedAt() != null ? ta.getAssignedAt().toLocalDate() : null);
            if (d != null && (earliest == null || d.isBefore(earliest))) earliest = d;
        }
        for (TaskSubmission s : subs) {
            LocalDate d = s.getWorkDate() != null ? s.getWorkDate() : s.getSubmissionDate();
            if (d != null && (earliest == null || d.isBefore(earliest))) earliest = d;
        }
        return earliest;
    }

    private LocalDate minDate(LocalDate a, LocalDate b) {
        return a.isBefore(b) ? a : b;
    }

    private String deriveTier(Double rating) {
        if (rating == null) return "Pending Data";
        if (rating >= 4.5) return "Outstanding";
        if (rating >= 4.0) return "Excellent";
        if (rating >= 3.5) return "Great";
        if (rating >= 3.0) return "Good";
        return "Satisfactory";
    }

    private static BigDecimal toBd(Double v) {
        return v == null ? null : BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal nvl(BigDecimal v, BigDecimal fallback) {
        return v != null ? v : fallback;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
