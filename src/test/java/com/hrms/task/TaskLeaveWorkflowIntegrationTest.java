package com.hrms.task;

import com.hrms.attendance.application.AttendanceCalendarSupport;
import com.hrms.attendance.application.ShiftPolicyService;
import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.attendance.infrastructure.AttendancePolicyRepository;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.Holiday;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.LeaveType;
import com.hrms.leave.domain.enums.HalfDaySession;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.infrastructure.HolidayRepository;
import com.hrms.leave.infrastructure.LeaveRepository;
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
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TaskLeaveWorkflowIntegrationTest {

    private EmployeeRepository employeeRepo;
    private TaskRepository taskRepo;
    private TaskAssignmentRepository assignmentRepo;
    private TaskSubmissionRepository submissionRepo;
    private TaskDeadlineExtensionRepository extensionRepo;
    private AttendancePolicyRepository attendancePolicyRepo;
    private LeaveRepository leaveRepo;
    private HolidayRepository holidayRepo;
    private AttendanceCalendarSupport calendarSupport;
    private TaskActivityService activityService;
    private TaskNotificationService notificationService;
    private AccessScopeService scope;
    private TaskAssignmentSyncService assignmentSync;
    private TaskDeadlineCalculationService deadlineService;
    private TaskDailyReportService dailyReportService;
    private SubmitTaskProofUseCase submitProofUseCase;
    private ReviewSubmissionUseCase reviewSubmissionUseCase;
    private GetTaskByIdUseCase getTaskByIdUseCase;

    private Branch hq;
    private Department eng;
    private Employee admin, mgr1, emp1, emp2;

    private final List<Task> tasks = new ArrayList<>();
    private final List<TaskAssignment> assignments = new ArrayList<>();
    private final List<TaskSubmission> submissions = new ArrayList<>();
    private final List<TaskDeadlineExtension> extensions = new ArrayList<>();
    private final List<Leave> leaves = new ArrayList<>();
    private final List<Holiday> holidays = new ArrayList<>();
    private long seq = 100L;

    @BeforeEach
    void setup() {
        tasks.clear();
        assignments.clear();
        submissions.clear();
        extensions.clear();
        leaves.clear();
        holidays.clear();

        hq = new Branch();
        hq.setId(1L);
        hq.setName("HQ");

        eng = new Department();
        eng.setId(10L);
        eng.setName("Engineering");
        eng.setBranch(hq);

        admin = emp(1L, "admin@co.com", "Admin User", "ADMIN", null);
        mgr1 = emp(2L, "mgr@co.com", "Manager One", "MANAGER", null);
        emp1 = emp(3L, "alice@co.com", "Alice Dev", "EMPLOYEE", mgr1);
        emp2 = emp(4L, "bob@co.com", "Bob QA", "EMPLOYEE", mgr1);

        employeeRepo = mock(EmployeeRepository.class);
        List<Employee> all = List.of(admin, mgr1, emp1, emp2);
        when(employeeRepo.findByEmail(anyString())).thenAnswer(inv -> {
            String em = inv.getArgument(0);
            return all.stream().filter(x -> x.getEmail().equalsIgnoreCase(em)).findFirst();
        });
        when(employeeRepo.findById(anyLong())).thenAnswer(inv -> {
            Long id = inv.getArgument(0);
            return all.stream().filter(x -> x.getId().equals(id)).findFirst();
        });
        when(employeeRepo.findByManager_Id(anyLong())).thenAnswer(inv -> {
            Long mid = inv.getArgument(0);
            return all.stream().filter(x -> x.getManager() != null && x.getManager().getId().equals(mid)).toList();
        });

        taskRepo = mock(TaskRepository.class);
        when(taskRepo.findById(anyLong())).thenAnswer(inv -> {
            Long id = inv.getArgument(0);
            return tasks.stream().filter(t -> t.getId().equals(id)).findFirst();
        });
        when(taskRepo.findActiveById(anyLong())).thenAnswer(inv -> {
            Long id = inv.getArgument(0);
            return tasks.stream().filter(t -> t.getId().equals(id) && !Boolean.TRUE.equals(t.getIsDeleted())).findFirst();
        });
        when(taskRepo.findActiveByAssignedToIdIn(anyCollection())).thenAnswer(inv -> {
            Collection<Long> ids = inv.getArgument(0);
            return tasks.stream().filter(t -> t.getAssignedTo() != null && ids.contains(t.getAssignedTo().getId())).toList();
        });
        when(taskRepo.save(any(Task.class))).thenAnswer(inv -> {
            Task t = inv.getArgument(0);
            if (t.getId() == null) t.setId(seq++);
            if (tasks.stream().noneMatch(x -> x.getId().equals(t.getId()))) tasks.add(t);
            return t;
        });

        assignmentRepo = mock(TaskAssignmentRepository.class);
        when(assignmentRepo.findByTask_IdAndIsActiveTrueOrderByIsPrimaryDescAssignedAtAsc(anyLong())).thenAnswer(inv -> {
            Long tid = inv.getArgument(0);
            return assignments.stream().filter(a -> a.getTask().getId().equals(tid) && Boolean.TRUE.equals(a.getIsActive())).toList();
        });
        when(assignmentRepo.findFirstByTask_IdAndAssignee_IdAndIsActiveTrueOrderByIsPrimaryDescIdAsc(anyLong(), anyLong())).thenAnswer(inv -> {
            Long tid = inv.getArgument(0);
            Long eid = inv.getArgument(1);
            return assignments.stream()
                    .filter(a -> a.getTask().getId().equals(tid) && a.getAssignee().getId().equals(eid) && Boolean.TRUE.equals(a.getIsActive()))
                    .findFirst();
        });
        when(assignmentRepo.findActiveTaskIdsByAssigneeId(anyLong())).thenAnswer(inv -> {
            Long eid = inv.getArgument(0);
            return assignments.stream().filter(a -> Boolean.TRUE.equals(a.getIsActive()) && a.getAssignee().getId().equals(eid))
                    .map(a -> a.getTask().getId()).distinct().toList();
        });
        when(assignmentRepo.save(any(TaskAssignment.class))).thenAnswer(inv -> {
            TaskAssignment a = inv.getArgument(0);
            if (a.getId() == null) a.setId(seq++);
            if (assignments.stream().noneMatch(x -> x.getId().equals(a.getId()))) assignments.add(a);
            return a;
        });

        submissionRepo = mock(TaskSubmissionRepository.class);
        when(submissionRepo.findById(anyLong())).thenAnswer(inv -> {
            Long id = inv.getArgument(0);
            return submissions.stream().filter(s -> s.getId().equals(id)).findFirst();
        });
        when(submissionRepo.findByIdForUpdate(anyLong())).thenAnswer(inv -> {
            Long id = inv.getArgument(0);
            return submissions.stream().filter(s -> s.getId().equals(id)).findFirst();
        });
        when(submissionRepo.findByTaskOrderBySubmittedAtDesc(any(Task.class))).thenAnswer(inv -> {
            Task t = inv.getArgument(0);
            return submissions.stream().filter(s -> s.getTask().getId().equals(t.getId())).toList();
        });
        when(submissionRepo.findDailyReportsForEmployeeAndDate(anyLong(), anyLong(), any(LocalDate.class))).thenAnswer(inv -> {
            Long tid = inv.getArgument(0);
            Long eid = inv.getArgument(1);
            LocalDate d = inv.getArgument(2);
            return submissions.stream()
                    .filter(s -> !Boolean.TRUE.equals(s.getFinalSubmission()))
                    .filter(s -> s.getTask().getId().equals(tid) && s.getSubmittedBy().getId().equals(eid))
                    .filter(s -> d.equals(s.getWorkDate() != null ? s.getWorkDate() : s.getSubmissionDate()))
                    .sorted(Comparator.comparing(s -> s.getRevisionNo() != null ? s.getRevisionNo() : 1, Comparator.reverseOrder()))
                    .toList();
        });
        when(submissionRepo.findDailyReportsByTaskId(anyLong())).thenAnswer(inv -> {
            Long tid = inv.getArgument(0);
            return submissions.stream().filter(s -> !Boolean.TRUE.equals(s.getFinalSubmission()) && s.getTask().getId().equals(tid)).toList();
        });
        when(submissionRepo.save(any(TaskSubmission.class))).thenAnswer(inv -> {
            TaskSubmission s = inv.getArgument(0);
            if (s.getId() == null) s.setId(seq++);
            if (submissions.stream().noneMatch(x -> x.getId().equals(s.getId()))) submissions.add(s);
            return s;
        });

        extensionRepo = mock(TaskDeadlineExtensionRepository.class);
        when(extensionRepo.existsByTask_IdAndEmployee_IdAndLeaveRequestIdAndApprovalStatusIn(
                anyLong(), anyLong(), anyLong(), anyCollection())).thenAnswer(inv -> {
            Long tid = inv.getArgument(0);
            Long eid = inv.getArgument(1);
            Long lid = inv.getArgument(2);
            Collection<String> sts = inv.getArgument(3);
            return extensions.stream().anyMatch(x ->
                    x.getTask().getId().equals(tid)
                            && x.getEmployee().getId().equals(eid)
                            && Objects.equals(x.getLeaveRequestId(), lid)
                            && sts.contains(x.getApprovalStatus()));
        });
        when(extensionRepo.save(any(TaskDeadlineExtension.class))).thenAnswer(inv -> {
            TaskDeadlineExtension x = inv.getArgument(0);
            if (x.getId() == null) x.setId(seq++);
            if (extensions.stream().noneMatch(e -> e.getId().equals(x.getId()))) extensions.add(x);
            return x;
        });
        when(extensionRepo.findById(anyLong())).thenAnswer(inv -> {
            Long id = inv.getArgument(0);
            return extensions.stream().filter(x -> x.getId().equals(id)).findFirst();
        });
        when(extensionRepo.findByTask_IdOrderByCreatedAtDesc(anyLong())).thenAnswer(inv -> {
            Long tid = inv.getArgument(0);
            return extensions.stream().filter(x -> x.getTask().getId().equals(tid)).toList();
        });

        attendancePolicyRepo = mock(AttendancePolicyRepository.class);
        AttendancePolicy ap = new AttendancePolicy();
        ap.setIsActive(true);
        ap.setWeeklyOffPolicy("SAT_SUN");
        when(attendancePolicyRepo.findFirstByIsActiveTrueOrderByIdDesc()).thenReturn(Optional.of(ap));

        leaveRepo = mock(LeaveRepository.class);
        when(leaveRepo.findByEmployeeAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
                any(Employee.class), any(LocalDate.class), any(LocalDate.class))).thenAnswer(inv -> {
            Employee e = inv.getArgument(0);
            LocalDate end = inv.getArgument(1);
            LocalDate start = inv.getArgument(2);
            return leaves.stream()
                    .filter(l -> l.getEmployee().getId().equals(e.getId()))
                    .filter(l -> !l.getStartDate().isAfter(end) && !l.getEndDate().isBefore(start))
                    .toList();
        });
        holidayRepo = mock(HolidayRepository.class);
        when(holidayRepo.findByDateBetween(any(LocalDate.class), any(LocalDate.class))).thenAnswer(inv -> {
            LocalDate start = inv.getArgument(0);
            LocalDate end = inv.getArgument(1);
            return holidays.stream().filter(h -> !h.getDate().isBefore(start) && !h.getDate().isAfter(end)).toList();
        });

        calendarSupport = new AttendanceCalendarSupport(leaveRepo, holidayRepo, null, null);
        scope = new AccessScopeService(employeeRepo, assignmentRepo, false);
        activityService = mock(TaskActivityService.class);
        notificationService = mock(TaskNotificationService.class);
        assignmentSync = new TaskAssignmentSyncService(assignmentRepo);
        ShiftPolicyService shiftPolicyService = mock(ShiftPolicyService.class);
        when(shiftPolicyService.resolveEffectiveShift(isNull(), any())).thenReturn(
                new ShiftPolicyService.ResolvedShift("GS", "General Shift", java.time.LocalTime.of(9, 0), java.time.LocalTime.of(17, 0), 8.0, 0, 15, false));

        deadlineService = new TaskDeadlineCalculationService(
                employeeRepo, taskRepo, assignmentRepo, extensionRepo, attendancePolicyRepo,
                calendarSupport, shiftPolicyService, leaveRepo, scope, activityService, notificationService, null, false);

        CreateTaskUseCase createTaskUseCase = new CreateTaskUseCase(taskRepo, employeeRepo, null, null, scope, null, assignmentRepo, assignmentSync, activityService, notificationService, null, null);
        GetTaskSubmissionsUseCase mapper = new GetTaskSubmissionsUseCase(taskRepo, submissionRepo, scope, null, null);
        FileStorageService storage = mock(FileStorageService.class);
        when(storage.store(any(), anyLong())).thenReturn(new FileStorageService.StoredFile("proof.pdf", "/tmp/proof.pdf"));

        dailyReportService = new TaskDailyReportService(
                taskRepo, submissionRepo, scope, activityService, notificationService, assignmentSync,
                createTaskUseCase, storage, null, assignmentRepo, null);
        // inject calendarSupport safely via reflection for unit test
        org.springframework.test.util.ReflectionTestUtils.setField(dailyReportService, "calendarSupport", calendarSupport);

        submitProofUseCase = new SubmitTaskProofUseCase(
                taskRepo, submissionRepo, scope, storage, mapper, assignmentSync, activityService, notificationService, assignmentRepo);
        reviewSubmissionUseCase = new ReviewSubmissionUseCase(
                submissionRepo, taskRepo, scope, mapper, createTaskUseCase, assignmentSync, activityService, notificationService, null, null);
        getTaskByIdUseCase = new GetTaskByIdUseCase(
                taskRepo,
                mock(TaskCommentRepository.class),
                mock(TaskChangeRequestRepository.class),
                createTaskUseCase,
                scope);
    }

    private Employee emp(Long id, String email, String name, String roleName, Employee mgr) {
        Employee e = new Employee();
        e.setId(id);
        e.setEmail(email);
        e.setEmployeeCode("E" + id);
        String[] p = name.split(" ", 2);
        e.setFirstName(p[0]);
        e.setLastName(p.length > 1 ? p[1] : "");
        Role r = new Role();
        r.setName(roleName);
        e.setRole(r);
        e.setDepartment(eng);
        e.setBranch(hq);
        e.setManager(mgr);
        e.setIsActive(true);
        e.setIsDeleted(false);
        e.setJoiningDate(LocalDate.of(2025, 1, 1));
        return e;
    }

    private Task seedTask(Long id, TaskStatus status, LocalDate start, LocalDate due, Employee... assignees) {
        Task t = new Task();
        t.setId(id);
        t.setTaskCode("TSK-" + id);
        t.setTitle("Task " + id);
        t.setAssignedTo(assignees[0]);
        t.setAssignedBy(mgr1);
        t.setDepartment(eng);
        t.setBranch(hq);
        t.setStatus(status);
        t.setPriority(TaskPriority.HIGH);
        t.setStartDate(start.atStartOfDay());
        t.setDueDate(due.atTime(18, 0));
        t.setOriginalDueDate(due.atTime(18, 0));
        t.setEffectiveDueDate(due.atTime(18, 0));
        t.setApprovedProgress(0);
        t.setReportedProgress(0);
        t.setProgress(0);
        t.setIsDeleted(false);
        t.setIsArchived(false);
        tasks.add(t);

        for (int i = 0; i < assignees.length; i++) {
            TaskAssignment a = new TaskAssignment();
            a.setId(seq++);
            a.setTask(t);
            a.setAssignee(assignees[i]);
            a.setIsPrimary(i == 0);
            a.setIsActive(true);
            a.setAssignmentStatus(status.name());
            a.setAllocationWeight(new BigDecimal(assignees.length == 2 ? "50.00" : "100.00"));
            a.setAssignedAt(LocalDateTime.now().minusDays(2));
            assignments.add(a);
        }
        return t;
    }

    @Test
    @DisplayName("TEST 05: Employee accessing another employee's task is blocked with 403")
    void test05_employeeCannotAccessOthersTask() {
        Task t = seedTask(501L, TaskStatus.IN_PROGRESS, LocalDate.now().minusDays(1), LocalDate.now().plusDays(4), emp1);
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> getTaskByIdUseCase.execute(t.getId(), emp2.getEmail()));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    @DisplayName("TEST 07, 10, 11, 12, 13, 14: Daily report & final proof workflow, duplicate guard, and multi-assignee partial completion")
    void testDailyAndFinalSubmissionRules() {
        LocalDate start = LocalDate.now().minusDays(2);
        LocalDate due = LocalDate.now().plusDays(5);
        Task t = seedTask(502L, TaskStatus.IN_PROGRESS, start, due, emp1, emp2);

        // TEST 07: Duplicate daily report for same day is blocked
        TaskDailyReportRequest dr1 = new TaskDailyReportRequest();
        dr1.setWorkDescription("Built API module");
        dr1.setHoursWorked(4.0);
        dr1.setCompletionPercentage(40);
        dailyReportService.create(t.getId(), dr1, emp1.getEmail());

        ResponseStatusException dupDaily = assertThrows(ResponseStatusException.class,
                () -> dailyReportService.create(t.getId(), dr1, emp1.getEmail()));
        assertEquals(HttpStatus.CONFLICT, dupDaily.getStatusCode());

        // TEST 10: Final submission without file OR link is blocked
        SubmitProofRequest noProof = new SubmitProofRequest();
        noProof.setNote("Done everything");
        noProof.setProgress(100);
        noProof.setFinalSubmission(true);
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> submitProofUseCase.execute(t.getId(), noProof, emp1.getEmail())).getStatusCode());

        // TEST 11: Final submission WITH proof succeeds for emp1 while keeping multi-assignee task IN_PROGRESS until emp2 finishes
        SubmitProofRequest withProof = new SubmitProofRequest();
        withProof.setNote("All emp1 work verified");
        withProof.setProgress(100);
        withProof.setProofLink("https://github.com/org/repo/pull/99");
        withProof.setFinalSubmission(true);
        SubmissionResponse s1 = submitProofUseCase.execute(t.getId(), withProof, emp1.getEmail());

        // TEST 12: Daily report after emp1's final submission is blocked
        ResponseStatusException blockedAfterFinal = assertThrows(ResponseStatusException.class,
                () -> dailyReportService.create(t.getId(), dr1, emp1.getEmail()));
        assertEquals(HttpStatus.CONFLICT, blockedAfterFinal.getStatusCode());

        // TEST 13 (multi-assignee): Approving emp1's final work completes emp1's assignment (50% rollup) without marking whole task COMPLETED
        ReviewSubmissionRequest approveReq = new ReviewSubmissionRequest();
        approveReq.setApproved(true);
        approveReq.setComment("Great work");
        approveReq.setRating("HIGH");
        reviewSubmissionUseCase.execute(s1.getId(), approveReq, mgr1.getEmail());
        assertEquals(TaskStatus.IN_PROGRESS, t.getStatus());
        assertEquals(50, t.getApprovedProgress());

        // Now emp2 submits final work with proof and manager approves -> whole task becomes COMPLETED
        withProof.setFile(new MockMultipartFile("file", "proof.pdf", "application/pdf", new byte[]{1, 2, 3}));
        SubmissionResponse s2 = submitProofUseCase.execute(t.getId(), withProof, emp2.getEmail());
        assertEquals(TaskStatus.IN_REVIEW, t.getStatus());
        reviewSubmissionUseCase.execute(s2.getId(), approveReq, mgr1.getEmail());
        assertEquals(TaskStatus.COMPLETED, t.getStatus());
        assertEquals(100, t.getApprovedProgress());

        // TEST 14: Daily report after task completion is blocked
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> dailyReportService.create(t.getId(), dr1, emp2.getEmail())).getStatusCode());
    }

    @Test
    @DisplayName("TEST 15, 16, 17, 18, 19: Leave conflict, post-approval extension, weekends/holidays, idempotency, half-day leave")
    void testLeaveIntegrationAndIdempotency() {
        // 4 working-day task: Mon Dec 21 - Thu Dec 24, 2026
        LocalDate mon = LocalDate.of(2026, 12, 21);
        LocalDate thu = LocalDate.of(2026, 12, 24);
        // Holiday on Friday Dec 25 + Weekend Sat Dec 26 - Sun Dec 27
        Holiday xmas = new Holiday();
        xmas.setId(900L);
        xmas.setName("Christmas");
        xmas.setDate(LocalDate.of(2026, 12, 25));
        xmas.setIsActive(true);
        xmas.setIsDeleted(false);
        holidays.add(xmas);

        // Employee has 2 approved leave days on Tue Dec 22 - Wed Dec 23
        Leave lv = new Leave();
        lv.setId(77L);
        lv.setEmployee(emp1);
        LeaveType lt = new LeaveType();
        lt.setName("Privilege Leave");
        lv.setLeaveType(lt);
        lv.setStartDate(LocalDate.of(2026, 12, 22));
        lv.setEndDate(LocalDate.of(2026, 12, 23));
        lv.setIsHalfDay(false);
        lv.setIsDeleted(false);
        lv.setStatus(LeaveStatus.APPROVED);
        leaves.add(lv);

        // TEST 15 & 17: Skipping Tue/Wed (leave), Fri (holiday), Sat/Sun (weekend) -> 2 remaining working days land on Mon Dec 28 & Tue Dec 29
        LeaveOverlapCheckResponse check = deadlineService.checkEmployeeLeaveOverlap(emp1.getId(), mon, thu, admin.getEmail());
        assertTrue(check.isHasOverlap());
        assertEquals(4, check.getTotalScheduledWorkingDays());
        assertEquals(2.0, check.getApprovedLeaveDays());
        assertEquals(2, check.getAvailableWorkingDays());
        assertEquals(LocalDate.of(2026, 12, 29), check.getSuggestedDeadline());

        // TEST 16 & 18: Post-approval leave event creates PENDING recommendation and is idempotent if called twice
        Task t = seedTask(503L, TaskStatus.IN_PROGRESS, mon, thu, emp1);
        t.setPlannedWorkingHours(32.0);
        List<TaskDeadlineExtensionDto> firstPass = deadlineService.handleLeaveApprovedEvent(lv);
        assertEquals(1, firstPass.size());
        assertEquals("PENDING", firstPass.get(0).getApprovalStatus());
        assertEquals(LocalDate.of(2026, 12, 29), firstPass.get(0).getRevisedDueDate().toLocalDate());
        verify(notificationService, times(1)).notify(eq(t), eq(mgr1), eq(emp1), eq("LEAVE_EXTENSION_PENDING"), anyString(), anyString());

        // Re-firing identical event does NOT duplicate extension
        List<TaskDeadlineExtensionDto> secondPass = deadlineService.handleLeaveApprovedEvent(lv);
        assertEquals(0, secondPass.size());

        // Apply extension -> task effective deadline updates
        deadlineService.applyPendingExtension(firstPass.get(0).getId(), "Manager approved extension", mgr1.getEmail());
        assertEquals(LocalDate.of(2026, 12, 29), t.getDueDate().toLocalDate());
        assertEquals(16.0, t.getLeaveExtensionHours());

        // TEST 19: Half-day leave check (0.5 days = 4h) & auto-extension mode
        leaves.clear();
        Leave halfLv = new Leave();
        halfLv.setId(88L);
        halfLv.setEmployee(emp2);
        halfLv.setLeaveType(lt);
        halfLv.setStartDate(LocalDate.of(2026, 12, 22));
        halfLv.setEndDate(LocalDate.of(2026, 12, 22));
        halfLv.setIsHalfDay(true);
        halfLv.setHalfDaySession(HalfDaySession.AFTERNOON);
        halfLv.setIsDeleted(false);
        halfLv.setStatus(LeaveStatus.APPROVED);
        leaves.add(halfLv);

        LeaveOverlapCheckResponse halfCheck = deadlineService.checkEmployeeLeaveOverlap(emp2.getId(), mon, thu, admin.getEmail());
        assertEquals(0.5, halfCheck.getApprovedLeaveDays());
        assertEquals(4.0, halfCheck.getLeaveOverlapHours());
        assertEquals(28.0, halfCheck.getAvailableWorkingHours());
    }
}
