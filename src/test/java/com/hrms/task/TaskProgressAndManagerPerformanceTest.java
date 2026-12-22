package com.hrms.task;

import com.hrms.attendance.application.AttendanceCalendarSupport;
import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.attendance.infrastructure.AttendancePolicyRepository;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.master.domain.Branch;
import com.hrms.master.domain.Department;
import com.hrms.master.domain.Role;
import com.hrms.task.application.*;
import com.hrms.task.domain.*;
import com.hrms.task.dto.*;
import com.hrms.task.infrastructure.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TaskProgressAndManagerPerformanceTest {

    private EmployeeRepository employeeRepo;
    private TaskRepository taskRepo;
    private TaskAssignmentRepository assignmentRepo;
    private TaskSubmissionRepository submissionRepo;
    private PerformanceReviewRepository reviewRepo;
    private PerformanceScoringPolicyRepository policyRepo;
    private PerformanceTaskContributionRepository contributionRepo;
    private AttendancePolicyRepository attendancePolicyRepo;
    private AttendanceCalendarSupport calendarSupport;

    private AccessScopeService scope;
    private TaskCalendarPolicyService calendarPolicyService;
    private TaskPerformanceService performanceService;
    private PerformanceDashboardService perfDashboardService;
    private TaskProgressDashboardService progressDashboardService;
    private DeleteTaskUseCase deleteTaskUseCase;
    private CreateTaskUseCase createTaskUseCase;

    private Branch hq;
    private Department eng;
    private Employee admin;
    private Employee hr;
    private Employee mgr1;
    private Employee mgr2;
    private Employee emp1;
    private Employee emp2;
    private Employee idleEmp;

    private final List<Task> tasks = new ArrayList<>();
    private final List<TaskAssignment> assignments = new ArrayList<>();
    private final List<TaskSubmission> submissions = new ArrayList<>();

    @BeforeEach
    void setUp() {
        tasks.clear();
        assignments.clear();
        submissions.clear();

        hq = new Branch();
        hq.setId(1L);
        hq.setName("HQ");

        eng = new Department();
        eng.setId(10L);
        eng.setName("Engineering");
        eng.setBranch(hq);

        admin = emp(1L, "admin@co.com", "Admin User", "ADMIN", null);
        hr = emp(2L, "hr@co.com", "HR Viewer", "HR", null);
        mgr1 = emp(3L, "mgr1@co.com", "Manager One", "MANAGER", null);
        mgr2 = emp(4L, "mgr2@co.com", "Manager Two", "MANAGER", null);
        emp1 = emp(5L, "emp1@co.com", "Alice Dev", "EMPLOYEE", mgr1);
        emp2 = emp(6L, "emp2@co.com", "Bob QA", "EMPLOYEE", mgr1);
        idleEmp = emp(7L, "idle@co.com", "Charlie Idle", "EMPLOYEE", mgr2);

        employeeRepo = mock(EmployeeRepository.class);
        List<Employee> allEmps = List.of(admin, hr, mgr1, mgr2, emp1, emp2, idleEmp);
        when(employeeRepo.findByEmail(anyString())).thenAnswer(inv -> {
            String em = inv.getArgument(0);
            return allEmps.stream().filter(e -> e.getEmail().equalsIgnoreCase(em)).findFirst();
        });
        when(employeeRepo.findById(anyLong())).thenAnswer(inv -> {
            Long id = inv.getArgument(0);
            return allEmps.stream().filter(e -> e.getId().equals(id)).findFirst();
        });
        when(employeeRepo.findByIsActiveTrueAndIsDeletedFalse()).thenReturn(allEmps);
        when(employeeRepo.findByManager_Id(anyLong())).thenAnswer(inv -> {
            Long mid = inv.getArgument(0);
            return allEmps.stream().filter(e -> e.getManager() != null && e.getManager().getId().equals(mid)).toList();
        });

        taskRepo = mock(TaskRepository.class);
        assignmentRepo = mock(TaskAssignmentRepository.class);
        submissionRepo = mock(TaskSubmissionRepository.class);
        reviewRepo = mock(PerformanceReviewRepository.class);
        policyRepo = mock(PerformanceScoringPolicyRepository.class);
        contributionRepo = mock(PerformanceTaskContributionRepository.class);
        attendancePolicyRepo = mock(AttendancePolicyRepository.class);
        calendarSupport = mock(AttendanceCalendarSupport.class);

        AttendancePolicy ap = new AttendancePolicy();
        ap.setIsActive(true);
        when(attendancePolicyRepo.findFirstByIsActiveTrueOrderByIdDesc()).thenReturn(Optional.of(ap));
        when(calendarSupport.fetchActiveHolidays(any(), any())).thenReturn(List.of());
        when(calendarSupport.getApprovedLeavesForEmployees(anyCollection(), any(), any())).thenReturn(Map.of());

        seedScenarioData();

        when(assignmentRepo.findActiveTaskIdsByAssigneeId(anyLong())).thenAnswer(inv -> {
            Long eid = inv.getArgument(0);
            return assignments.stream()
                    .filter(a -> Boolean.TRUE.equals(a.getIsActive()) && a.getAssignee().getId().equals(eid))
                    .map(a -> a.getTask().getId())
                    .distinct().toList();
        });
        when(assignmentRepo.findActiveTaskIdsByAssigneeIds(anyCollection())).thenAnswer(inv -> {
            Collection<Long> ids = inv.getArgument(0);
            return assignments.stream()
                    .filter(a -> Boolean.TRUE.equals(a.getIsActive()) && ids.contains(a.getAssignee().getId()))
                    .map(a -> a.getTask().getId())
                    .distinct().toList();
        });
        when(assignmentRepo.findActiveTaskIdsByAssigneeManagerId(anyLong())).thenReturn(List.of());
        when(assignmentRepo.findActiveWithTaskByAssigneeIds(anyCollection())).thenAnswer(inv -> {
            Collection<Long> ids = inv.getArgument(0);
            return assignments.stream()
                    .filter(a -> Boolean.TRUE.equals(a.getIsActive()) && ids.contains(a.getAssignee().getId()))
                    .toList();
        });
        when(assignmentRepo.findActiveWithTaskByAssigneeId(anyLong())).thenAnswer(inv -> {
            Long id = inv.getArgument(0);
            return assignments.stream()
                    .filter(a -> Boolean.TRUE.equals(a.getIsActive()) && a.getAssignee().getId().equals(id))
                    .toList();
        });
        when(assignmentRepo.findByTask_IdInAndIsActiveTrue(anyCollection())).thenAnswer(inv -> {
            Collection<Long> tids = inv.getArgument(0);
            return assignments.stream()
                    .filter(a -> Boolean.TRUE.equals(a.getIsActive()) && tids.contains(a.getTask().getId()))
                    .toList();
        });

        when(taskRepo.findActiveByAssignedToIdIn(anyCollection())).thenAnswer(inv -> {
            Collection<Long> ids = inv.getArgument(0);
            return tasks.stream()
                    .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()) && !Boolean.TRUE.equals(t.getIsArchived()))
                    .filter(t -> t.getAssignedTo() != null && ids.contains(t.getAssignedTo().getId()))
                    .toList();
        });
        when(taskRepo.findByAssignedToAndIsDeletedFalse(any(Employee.class))).thenAnswer(inv -> {
            Employee e = inv.getArgument(0);
            return tasks.stream()
                    .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()))
                    .filter(t -> t.getAssignedTo() != null && t.getAssignedTo().getId().equals(e.getId()))
                    .toList();
        });
        when(taskRepo.findAllWithAssociationsByIdIn(anyCollection())).thenAnswer(inv -> {
            Collection<Long> ids = inv.getArgument(0);
            return tasks.stream().filter(t -> ids.contains(t.getId())).toList();
        });
        when(taskRepo.findById(anyLong())).thenAnswer(inv -> {
            Long id = inv.getArgument(0);
            return tasks.stream().filter(t -> t.getId().equals(id)).findFirst();
        });
        when(taskRepo.save(any(Task.class))).thenAnswer(inv -> inv.getArgument(0));
        when(taskRepo.findByParentTaskAndIsDeletedFalse(any(Task.class))).thenAnswer(inv -> {
            Task p = inv.getArgument(0);
            return tasks.stream()
                    .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()) && t.getParentTask() != null && t.getParentTask().getId().equals(p.getId()))
                    .toList();
        });
        when(taskRepo.countSubtasksByParentIds(anyCollection())).thenReturn(List.of());

        when(submissionRepo.findAllActiveBySubmittedByIdIn(anyCollection())).thenAnswer(inv -> {
            Collection<Long> ids = inv.getArgument(0);
            return submissions.stream()
                    .filter(s -> s.getSubmittedBy() != null && ids.contains(s.getSubmittedBy().getId()))
                    .toList();
        });
        when(submissionRepo.findAllActiveBySubmittedById(anyLong())).thenAnswer(inv -> {
            Long id = inv.getArgument(0);
            return submissions.stream()
                    .filter(s -> s.getSubmittedBy() != null && s.getSubmittedBy().getId().equals(id))
                    .toList();
        });
        when(submissionRepo.countDetailedReportMetricsByTaskIds(anyCollection())).thenAnswer(inv -> {
            Collection<Long> tids = inv.getArgument(0);
            long total = submissions.stream().filter(s -> tids.contains(s.getTask().getId())).count();
            long pending = submissions.stream().filter(s -> tids.contains(s.getTask().getId()) && s.getStatus() == SubmissionStatus.SUBMITTED).count();
            long approved = submissions.stream().filter(s -> tids.contains(s.getTask().getId()) && s.getStatus() == SubmissionStatus.APPROVED).count();
            long rejected = submissions.stream().filter(s -> tids.contains(s.getTask().getId()) && s.getStatus() == SubmissionStatus.REJECTED).count();
            return new Object[]{total, pending, approved, rejected};
        });
        when(submissionRepo.aggregateReportCountsByTaskIds(anyCollection())).thenReturn(List.of());
        when(submissionRepo.findNonDraftByTaskIds(anyCollection())).thenReturn(List.of());
        when(submissionRepo.findNonDraftByTaskIdsAndDateBetween(anyCollection(), any(), any())).thenReturn(submissions);

        scope = new AccessScopeService(employeeRepo, assignmentRepo, false);
        calendarPolicyService = new TaskCalendarPolicyService(attendancePolicyRepo, calendarSupport, null);
        performanceService = new TaskPerformanceService(
                employeeRepo, taskRepo, assignmentRepo, submissionRepo, reviewRepo,
                policyRepo, contributionRepo, calendarPolicyService);
        perfDashboardService = new PerformanceDashboardService(scope, employeeRepo, performanceService);
        progressDashboardService = new TaskProgressDashboardService(taskRepo, assignmentRepo, submissionRepo, scope);
        createTaskUseCase = new CreateTaskUseCase(taskRepo, employeeRepo, null, null, scope, null);
        deleteTaskUseCase = new DeleteTaskUseCase(taskRepo, scope, createTaskUseCase, null, null, submissionRepo, null, null, null, performanceService);
    }

    private Employee emp(Long id, String email, String name, String roleName, Employee mgr) {
        Employee e = new Employee();
        e.setId(id);
        e.setEmail(email);
        e.setEmployeeCode("E-" + id);
        String[] parts = name.split(" ", 2);
        e.setFirstName(parts[0]);
        e.setLastName(parts.length > 1 ? parts[1] : "");
        Role r = new Role();
        r.setName(roleName);
        e.setRole(r);
        e.setDepartment(eng);
        e.setBranch(hq);
        e.setManager(mgr);
        e.setIsActive(true);
        e.setIsDeleted(false);
        e.setIsRetirement(false);
        e.setJoiningDate(LocalDate.now().minusDays(60));
        return e;
    }

    private void seedScenarioData() {
        LocalDateTime now = LocalDateTime.now();

        Task t1 = task(101L, "API Auth", emp1, mgr1, TaskStatus.COMPLETED, 100, 100, now.plusDays(2), now.minusDays(1));
        Task t2 = task(102L, "UI Progress", emp1, mgr1, TaskStatus.IN_PROGRESS, 60, 80, now.plusDays(3), null);
        Task t3 = task(103L, "QA Suite", emp2, mgr1, TaskStatus.PENDING_APPROVAL, 0, 0, now.minusDays(1), null);
        Task t4 = task(104L, "Mgr Own Goal", mgr1, admin, TaskStatus.COMPLETED, 100, 100, now.plusDays(5), now);

        tasks.addAll(List.of(t1, t2, t3, t4));
        assignments.addAll(List.of(
                assign(1L, t1, emp1, 100),
                assign(2L, t2, emp1, 60),
                assign(3L, t3, emp2, 0),
                assign(4L, t4, mgr1, 100)
        ));

        TaskSubmission s1 = new TaskSubmission();
        s1.setId(501L);
        s1.setTask(t1);
        s1.setSubmittedBy(emp1);
        s1.setFinalSubmission(false);
        s1.setIsDraft(false);
        s1.setStatus(SubmissionStatus.APPROVED);
        s1.setQualityScore(3);
        s1.setQualityRating("HIGH");
        s1.setProgressPercent(100);
        s1.setWorkDate(LocalDate.now().minusDays(1));
        s1.setSubmissionDate(LocalDate.now().minusDays(1));
        s1.setSubmittedAt(now.minusHours(12));
        s1.setReviewedAt(now.minusHours(6)); // 6h turnaround

        TaskSubmission s2 = new TaskSubmission();
        s2.setId(502L);
        s2.setTask(t2);
        s2.setSubmittedBy(emp1);
        s2.setFinalSubmission(false);
        s2.setIsDraft(false);
        s2.setStatus(SubmissionStatus.SUBMITTED);
        s2.setProgressPercent(80);
        s2.setWorkDate(LocalDate.now());
        s2.setSubmissionDate(LocalDate.now());
        s2.setSubmittedAt(now.minusHours(2));

        submissions.addAll(List.of(s1, s2));
    }

    private Task task(Long id, String title, Employee to, Employee by, TaskStatus st, int appProg, int repProg, LocalDateTime due, LocalDateTime comp) {
        Task t = new Task();
        t.setId(id);
        t.setTaskCode("TSK-0" + id);
        t.setTitle(title);
        t.setAssignedTo(to);
        t.setAssignedBy(by);
        t.setDepartment(eng);
        t.setBranch(hq);
        t.setStatus(st);
        t.setPriority(TaskPriority.HIGH);
        t.setApprovedProgress(appProg);
        t.setProgress(appProg);
        t.setReportedProgress(repProg);
        t.setWeight(BigDecimal.ONE);
        t.setDueDate(due);
        t.setCompletedAt(comp);
        t.setUpdatedAt(LocalDateTime.now());
        t.setIsDeleted(false);
        t.setIsArchived(false);
        return t;
    }

    private TaskAssignment assign(Long id, Task t, Employee e, int appProg) {
        TaskAssignment a = new TaskAssignment();
        a.setId(id);
        a.setTask(t);
        a.setAssignee(e);
        a.setIsActive(true);
        a.setIsPrimary(true);
        a.setApprovedProgress(appProg);
        a.setReportedProgress(appProg);
        a.setProgressPercent(appProg);
        a.setAllocationWeight(new BigDecimal("100.00"));
        a.setAssignedAt(LocalDateTime.now().minusDays(3));
        return a;
    }

    @Test
    @DisplayName("Batch performance computation avoids N+1 queries and produces accurate Manager & Idle employee scores")
    void batchPerformanceAndManagerMetrics() {
        PerformanceDashboardDto dash = perfDashboardService.getDashboard(
                admin.getEmail(),
                new PerformanceDashboardService.PerfFilter(null, null, null, null, null, null, null, null),
                null, null);

        // Idle employee with 0 tasks is NOT penalized as poor performer
        PerformancePageResponse<TaskPerformanceSummaryDto> empPage = perfDashboardService.getEmployeesPaged(
                admin.getEmail(),
                new PerformanceDashboardService.PerfFilter(null, null, null, idleEmp.getId(), null, null, null, null),
                null, null, 0, 10, null);
        assertEquals(1, empPage.getTotalElements());
        TaskPerformanceSummaryDto idleSummary = empPage.getContent().get(0);
        assertFalse(idleSummary.isHasEvaluationData());
        assertNull(idleSummary.getCompositeScore());
        assertEquals("NO_EVALUATION_DATA", idleSummary.getCalculationStatus());

        // Manager 1 has 1 own completed task, 3 team tasks (1 completed, 1 overdue, 1 in progress), 1 pending review, 6h turnaround
        PerformancePageResponse<ManagerPerformanceDto> mgrPage = perfDashboardService.getManagersPaged(
                admin.getEmail(),
                new PerformanceDashboardService.PerfFilter(null, null, mgr1.getId(), null, null, null, null, null),
                null, null, 0, 10, null);
        assertEquals(1, mgrPage.getTotalElements());
        ManagerPerformanceDto m1 = mgrPage.getContent().get(0);
        assertEquals(2, m1.getTeamSize());
        assertEquals(1, m1.getOwnCompletedTasks());
        assertEquals(3, m1.getTeamEligibleTasks());
        assertEquals(1, m1.getTeamCompletedTasks());
        assertEquals(1, m1.getTeamOverdueTasks());
        assertEquals(1, m1.getPendingReviewWorkload());
        assertEquals(1, m1.getReviewedSubmissionsCount());
        assertEquals(6.0, m1.getAvgReviewTurnaroundHours());
        assertTrue(m1.isHasEvaluationData());
        assertNotNull(m1.getCompositeScore());

        // Verify batch methods were used instead of per-employee N+1 calls
        verify(assignmentRepo, never()).findActiveWithTaskByAssigneeId(anyLong());
        verify(submissionRepo, never()).findAllActiveBySubmittedById(anyLong());
        assertTrue(dash.getEvaluatedEmployeesCount() >= 3);
    }

    @Test
    @DisplayName("Employee role is blocked from viewing manager performance (403 Forbidden)")
    void employeeCannotViewManagerPerformance() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () ->
                perfDashboardService.getManagersPaged(
                        emp1.getEmail(),
                        new PerformanceDashboardService.PerfFilter(null, null, null, null, null, null, null, null),
                        null, null, 0, 10, null));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    @DisplayName("Task Progress summary & pagination compute authoritative approved progress and exclude rejected progress")
    @SuppressWarnings("unchecked")
    void taskProgressSummaryAndPagination() {
        when(taskRepo.findAll(any(Specification.class))).thenReturn(tasks);
        when(taskRepo.findAll(any(Specification.class), any(Pageable.class))).thenAnswer(inv -> {
            Pageable p = inv.getArgument(1);
            int start = Math.min((int) p.getOffset(), tasks.size());
            int end = Math.min(start + p.getPageSize(), tasks.size());
            return new PageImpl<>(tasks.subList(start, end), p, tasks.size());
        });

        TaskProgressSummaryDto summary = progressDashboardService.getSummary(
                admin.getEmail(),
                new TaskProgressDashboardService.ProgressFilter(
                        null, null, null, null, null, null,
                        null, null, null, null, null, null,
                        null, null, false, false, false, null),
                LocalDate.now().minusDays(6),
                LocalDate.now());

        assertEquals(4, summary.getTotalAssignedTasks());
        assertEquals(2, summary.getCompletedTasks());
        assertEquals(1, summary.getInProgressTasks());
        assertEquals(1, summary.getNotStartedTasks());
        assertEquals(1, summary.getOverdueTasks());
        assertEquals(1, summary.getPendingDailyReports());
        assertEquals(1, summary.getApprovedReports());
        // Weighted average of approvedProgress: (100 + 60 + 0 + 100) / 4 = 65.0%
        assertEquals(65.0, summary.getOverallCompletionPercentage());

        TaskProgressPageResponse page0 = progressDashboardService.getPagedTasks(
                admin.getEmail(), null, 0, 2, "approvedProgress,desc");
        assertEquals(2, page0.getContent().size());
        assertEquals(4, page0.getTotalElements());
        assertEquals(2, page0.getTotalPages());
        assertTrue(page0.isFirst());
        assertFalse(page0.isLast());
    }

    @Test
    @DisplayName("Archiving and unarchiving a subtask updates parent progress and task archive flag")
    void archiveAndUnarchiveRecalculatesParent() {
        Task parent = task(200L, "Parent", mgr1, admin, TaskStatus.IN_PROGRESS, 50, 50, LocalDateTime.now().plusDays(4), null);
        Task sub1 = task(201L, "Sub 1", emp1, mgr1, TaskStatus.COMPLETED, 100, 100, LocalDateTime.now().plusDays(2), LocalDateTime.now());
        sub1.setParentTask(parent);
        Task sub2 = task(202L, "Sub 2", emp2, mgr1, TaskStatus.IN_PROGRESS, 0, 0, LocalDateTime.now().plusDays(2), null);
        sub2.setParentTask(parent);
        tasks.addAll(List.of(parent, sub1, sub2));

        deleteTaskUseCase.archive(202L, mgr1.getEmail());
        assertTrue(Boolean.TRUE.equals(sub2.getIsArchived()));
        // Only sub1 (100%) remains unarchived -> parent progress becomes 100%
        assertEquals(100, parent.getApprovedProgress());

        deleteTaskUseCase.unarchive(202L, mgr1.getEmail());
        assertFalse(Boolean.TRUE.equals(sub2.getIsArchived()));
        // Both sub1 (100%) and sub2 (0%) active -> parent progress recalculates back to 50%
        assertEquals(50, parent.getApprovedProgress());
    }

    @Test
    @DisplayName("Scale benchmark (50 employees, 200 tasks): batch dashboard and paginated APIs complete under 500ms without N+1")
    @SuppressWarnings("unchecked")
    void scaleLatencyBenchmark50Employees200Tasks() {
        List<Employee> benchEmps = new ArrayList<>();
        benchEmps.add(admin);
        List<Employee> managers = new ArrayList<>();
        for (int m = 0; m < 5; m++) {
            Employee mgr = emp(1000L + m, "bmgr" + m + "@co.com", "Bench Manager" + m, "MANAGER", null);
            managers.add(mgr);
            benchEmps.add(mgr);
        }
        for (int e = 0; e < 44; e++) {
            Employee mgr = managers.get(e % managers.size());
            benchEmps.add(emp(2000L + e, "bemp" + e + "@co.com", "Bench Employee" + e, "EMPLOYEE", mgr));
        }

        tasks.clear();
        assignments.clear();
        submissions.clear();
        LocalDateTime now = LocalDateTime.now();
        for (int i = 0; i < 200; i++) {
            Employee assignee = benchEmps.get(1 + (i % (benchEmps.size() - 1)));
            Employee assigner = assignee.getManager() != null ? assignee.getManager() : admin;
            TaskStatus status = (i % 3 == 0) ? TaskStatus.COMPLETED : ((i % 3 == 1) ? TaskStatus.IN_PROGRESS : TaskStatus.PENDING_APPROVAL);
            int prog = status == TaskStatus.COMPLETED ? 100 : (status == TaskStatus.IN_PROGRESS ? 50 : 0);
            Task t = task(5000L + i, "Bench Task " + i, assignee, assigner, status, prog, prog,
                    now.plusDays((i % 10) - 3), status == TaskStatus.COMPLETED ? now.minusHours(4) : null);
            tasks.add(t);
            assignments.add(assign(6000L + i, t, assignee, prog));

            TaskSubmission sub = new TaskSubmission();
            sub.setId(7000L + i);
            sub.setTask(t);
            sub.setSubmittedBy(assignee);
            sub.setFinalSubmission(false);
            sub.setIsDraft(false);
            sub.setStatus(i % 2 == 0 ? SubmissionStatus.APPROVED : SubmissionStatus.SUBMITTED);
            sub.setQualityScore(i % 2 == 0 ? 3 : null);
            sub.setProgressPercent(prog);
            sub.setWorkDate(LocalDate.now().minusDays(i % 5));
            sub.setSubmissionDate(sub.getWorkDate());
            sub.setSubmittedAt(now.minusHours(8));
            if (i % 2 == 0) sub.setReviewedAt(now.minusHours(4));
            submissions.add(sub);
        }

        when(employeeRepo.findByEmail(anyString())).thenAnswer(inv -> {
            String em = inv.getArgument(0);
            return benchEmps.stream().filter(x -> x.getEmail().equalsIgnoreCase(em)).findFirst();
        });
        when(employeeRepo.findByIsActiveTrueAndIsDeletedFalse()).thenReturn(benchEmps);
        when(taskRepo.findAll(any(Specification.class))).thenReturn(tasks);
        when(taskRepo.findAll(any(Specification.class), any(Pageable.class))).thenAnswer(inv -> {
            Pageable p = inv.getArgument(1);
            int start = Math.min((int) p.getOffset(), tasks.size());
            int end = Math.min(start + p.getPageSize(), tasks.size());
            return new PageImpl<>(tasks.subList(start, end), p, tasks.size());
        });

        long t0 = System.nanoTime();
        PerformanceDashboardDto dash = perfDashboardService.getDashboard(
                admin.getEmail(),
                new PerformanceDashboardService.PerfFilter(null, null, null, null, null, null, null, null),
                null, null);
        long dashMs = (System.nanoTime() - t0) / 1_000_000;

        long t1 = System.nanoTime();
        PerformancePageResponse<TaskPerformanceSummaryDto> empPage = perfDashboardService.getEmployeesPaged(
                admin.getEmail(),
                new PerformanceDashboardService.PerfFilter(null, null, null, null, null, null, null, null),
                null, null, 0, 10, "performance,desc");
        long empPageMs = (System.nanoTime() - t1) / 1_000_000;

        long t2 = System.nanoTime();
        PerformancePageResponse<ManagerPerformanceDto> mgrPage = perfDashboardService.getManagersPaged(
                admin.getEmail(),
                new PerformanceDashboardService.PerfFilter(null, null, null, null, null, null, null, null),
                null, null, 0, 10, "performance,desc");
        long mgrPageMs = (System.nanoTime() - t2) / 1_000_000;

        long t3 = System.nanoTime();
        TaskProgressSummaryDto progSummary = progressDashboardService.getSummary(
                admin.getEmail(), null, null, null);
        long progSummaryMs = (System.nanoTime() - t3) / 1_000_000;

        long t4 = System.nanoTime();
        TaskProgressPageResponse progPage = progressDashboardService.getPagedTasks(
                admin.getEmail(), null, 0, 10, "updatedAt,desc");
        long progPageMs = (System.nanoTime() - t4) / 1_000_000;

        System.out.printf("BENCHMARK_50EMP_200TASKS: perfDash=%dms, empPaged=%dms, mgrPaged=%dms, progSummary=%dms, progPaged=%dms%n",
                dashMs, empPageMs, mgrPageMs, progSummaryMs, progPageMs);

        assertEquals(10, empPage.getContent().size());
        assertEquals(5, mgrPage.getContent().size());
        assertEquals(200, progSummary.getTotalAssignedTasks());
        assertEquals(10, progPage.getContent().size());
        assertNotNull(dash);
        assertTrue(dashMs < 500, "perfDash exceeded 500ms: " + dashMs);
        assertTrue(empPageMs < 500, "empPaged exceeded 500ms: " + empPageMs);
        assertTrue(mgrPageMs < 500, "mgrPaged exceeded 500ms: " + mgrPageMs);
        assertTrue(progSummaryMs < 500, "progSummary exceeded 500ms: " + progSummaryMs);
        assertTrue(progPageMs < 500, "progPage exceeded 500ms: " + progPageMs);

        verify(assignmentRepo, never()).findActiveWithTaskByAssigneeId(anyLong());
        verify(submissionRepo, never()).findAllActiveBySubmittedById(anyLong());
    }
}
