package com.hrms.task;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.attendance.application.AttendanceCalendarSupport;
import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.attendance.infrastructure.AttendancePolicyRepository;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.infrastructure.LeaveRepository;
import com.hrms.master.domain.Branch;
import com.hrms.master.domain.Department;
import com.hrms.master.domain.Role;
import com.hrms.master.infrastructure.BranchRepository;
import com.hrms.master.infrastructure.DepartmentRepository;
import com.hrms.task.application.*;
import com.hrms.task.domain.*;
import com.hrms.task.dto.*;
import com.hrms.task.infrastructure.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Automated End-to-End Test Suite covering Scenarios 1 through 15:
 * - Empty DB state (0 tasks, NO_EVALUATION_DATA)
 * - Admin bulk task creation (5 tasks) & individual/shared assignments
 * - Role-based visibility & HR strict read-only (403)
 * - Separate employee-reported vs manager-approved progress snapshots
 * - Change requests preserving approved progress & revision-tracked resubmission
 * - 100% completion, approval idempotency (409 Conflict), reopening recalculation, finalized review preservation
 * - Parent-subtask equal & weighted rollups + mandatory subtask completion guard + circular dependency guard
 * - Report deletion restoring previous valid approved progress & recalculating metrics
 * - Attendance/Leave/Weekend non-penalizing reporting consistency
 */
class TaskPerformanceEndToEndTest {

    // In-memory stateful stores simulating isolated DB tables
    private final Map<Long, Employee> employeeStore = new LinkedHashMap<>();
    private final Map<Long, Task> taskStore = new LinkedHashMap<>();
    private final Map<Long, TaskAssignment> assignmentStore = new LinkedHashMap<>();
    private final Map<Long, TaskSubmission> submissionStore = new LinkedHashMap<>();
    private final Map<Long, TaskDependency> dependencyStore = new LinkedHashMap<>();
    private final Map<Long, PerformanceReview> reviewStore = new LinkedHashMap<>();
    private final Map<Long, PerformanceScoringPolicy> policyStore = new LinkedHashMap<>();
    private final List<PerformanceTaskContribution> contributionStore = new ArrayList<>();
    private final List<Leave> leaveStore = new ArrayList<>();
    private final List<TaskActivityLog> activityStore = new ArrayList<>();

    private final AtomicLong taskSeq = new AtomicLong(1);
    private final AtomicLong assignSeq = new AtomicLong(1);
    private final AtomicLong subSeq = new AtomicLong(1);
    private final AtomicLong depSeq = new AtomicLong(1);
    private final AtomicLong revSeq = new AtomicLong(1);
    private final AtomicLong polSeq = new AtomicLong(1);
    private final AtomicLong contribSeq = new AtomicLong(1);

    private EmployeeRepository employeeRepo;
    private TaskRepository taskRepo;
    private TaskAssignmentRepository assignmentRepo;
    private TaskSubmissionRepository submissionRepo;
    private TaskDependencyRepository dependencyRepo;
    private PerformanceReviewRepository reviewRepo;
    private PerformanceScoringPolicyRepository policyRepo;
    private PerformanceTaskContributionRepository contributionRepo;
    private DepartmentRepository departmentRepo;
    private BranchRepository branchRepo;
    private LeaveRepository leaveRepo;
    private AttendancePolicyRepository attendancePolicyRepo;
    private AttendanceCalendarSupport calendarSupport;
    private TaskActivityLogRepository activityLogRepo;
    private TaskNotificationRepository notificationRepo;
    private TaskCommentRepository commentRepo;

    private AccessScopeService scope;
    private TaskAssignmentSyncService assignmentSync;
    private TaskCalendarPolicyService calendarPolicyService;
    private TaskPerformanceService performanceService;
    private CreateTaskUseCase createTaskUseCase;
    private BulkCreateTasksUseCase bulkCreateTasksUseCase;
    private BulkAssignTasksUseCase bulkAssignTasksUseCase;
    private AddTaskDependencyUseCase dependencyUseCase;
    private UpdateTaskStatusUseCase statusUseCase;
    private DeleteTaskUseCase deleteTaskUseCase;
    private TaskDailyReportService dailyReportService;
    private GetTaskSubmissionsUseCase submissionsMapper;
    private SubmitTaskProofUseCase submitProofUseCase;
    private ReviewSubmissionUseCase reviewSubmissionUseCase;
    private GetAllTasksUseCase getAllTasksUseCase;
    private TaskDashboardService dashboardService;
    private GetPerformanceListUseCase perfListUseCase;
    private GetPerformanceStatsUseCase perfStatsUseCase;
    private StartReviewUseCase startReviewUseCase;
    private GetAssignableEmployeesUseCase assignableEmployeesUseCase;

    private Department engDept;
    private Department hrDept;
    private Branch hqBranch;
    private Employee admin;
    private Employee hr;
    private Employee manager;
    private Employee otherManager;
    private Employee emp1;
    private Employee emp2;
    private Employee otherEmp;

    @BeforeEach
    void setUp() {
        taskStore.clear();
        assignmentStore.clear();
        submissionStore.clear();
        dependencyStore.clear();
        reviewStore.clear();
        policyStore.clear();
        contributionStore.clear();
        leaveStore.clear();
        activityStore.clear();
        employeeStore.clear();

        hqBranch = new Branch();
        hqBranch.setId(1L);
        hqBranch.setName("HQ");

        engDept = new Department();
        engDept.setId(10L);
        engDept.setName("Engineering");
        engDept.setBranch(hqBranch);

        hrDept = new Department();
        hrDept.setId(20L);
        hrDept.setName("Human Resources");
        hrDept.setBranch(hqBranch);

        admin = makeEmployee(1L, "admin@company.com", "Admin User", "ADMIN", engDept, null);
        hr = makeEmployee(2L, "hr@company.com", "HR Viewer", "HR", hrDept, null);
        manager = makeEmployee(3L, "mgr@company.com", "Team Manager", "MANAGER", engDept, null);
        otherManager = makeEmployee(6L, "mgr2@company.com", "Other Manager", "MANAGER", engDept, null);
        emp1 = makeEmployee(4L, "emp1@company.com", "Alice Dev", "EMPLOYEE", engDept, manager);
        emp2 = makeEmployee(5L, "emp2@company.com", "Bob Dev", "EMPLOYEE", engDept, manager);
        otherEmp = makeEmployee(7L, "emp3@company.com", "Charlie Other", "EMPLOYEE", engDept, otherManager);

        setupRepositories();
        wireUseCases();
    }

    private Employee makeEmployee(Long id, String email, String fullName, String roleName, Department dept, Employee mgr) {
        Employee e = new Employee();
        e.setId(id);
        e.setEmail(email);
        e.setEmployeeCode("EMP-" + id);
        String[] parts = fullName.split(" ", 2);
        e.setFirstName(parts[0]);
        e.setLastName(parts.length > 1 ? parts[1] : "");
        Role role = new Role();
        role.setName(roleName);
        e.setRole(role);
        e.setDepartment(dept);
        e.setBranch(hqBranch);
        e.setManager(mgr);
        e.setIsActive(true);
        e.setIsDeleted(false);
        e.setJoiningDate(LocalDate.now().minusDays(90));
        employeeStore.put(id, e);
        return e;
    }

    @SuppressWarnings("unchecked")
    private void setupRepositories() {
        employeeRepo = mock(EmployeeRepository.class);
        when(employeeRepo.findByEmail(anyString())).thenAnswer(inv -> {
            String email = inv.getArgument(0);
            return employeeStore.values().stream()
                    .filter(e -> email != null && email.equalsIgnoreCase(e.getEmail()))
                    .findFirst();
        });
        when(employeeRepo.findById(anyLong())).thenAnswer(inv -> Optional.ofNullable(employeeStore.get(inv.<Long>getArgument(0))));
        when(employeeRepo.findByIsActiveTrueAndIsDeletedFalse()).thenAnswer(inv -> new ArrayList<>(employeeStore.values()));
        when(employeeRepo.findByManager_Id(anyLong())).thenAnswer(inv -> {
            Long mid = inv.getArgument(0);
            return employeeStore.values().stream()
                    .filter(e -> e.getManager() != null && Objects.equals(e.getManager().getId(), mid))
                    .toList();
        });

        departmentRepo = mock(DepartmentRepository.class);
        when(departmentRepo.findById(10L)).thenReturn(Optional.of(engDept));
        when(departmentRepo.findById(20L)).thenReturn(Optional.of(hrDept));

        branchRepo = mock(BranchRepository.class);
        when(branchRepo.findById(1L)).thenReturn(Optional.of(hqBranch));

        taskRepo = mock(TaskRepository.class);
        when(taskRepo.save(any(Task.class))).thenAnswer(inv -> saveTask(inv.getArgument(0)));
        when(taskRepo.saveAll(anyIterable())).thenAnswer(inv -> {
            List<Task> saved = new ArrayList<>();
            for (Task t : inv.<Iterable<Task>>getArgument(0)) {
                saved.add(saveTask(t));
            }
            return saved;
        });
        when(taskRepo.findById(anyLong())).thenAnswer(inv -> Optional.ofNullable(taskStore.get(inv.<Long>getArgument(0))));
        when(taskRepo.findActiveById(anyLong())).thenAnswer(inv -> {
            Task t = taskStore.get(inv.<Long>getArgument(0));
            return (t != null && !Boolean.TRUE.equals(t.getIsDeleted())) ? Optional.of(t) : Optional.empty();
        });
        when(taskRepo.findAllActiveWithAssociations()).thenAnswer(inv -> taskStore.values().stream()
                .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()))
                .toList());
        when(taskRepo.findActiveParentsWithAssociations()).thenAnswer(inv -> taskStore.values().stream()
                .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()))
                .filter(t -> t.getParentTask() == null)
                .toList());
        when(taskRepo.findByIsDeletedFalse()).thenAnswer(inv -> taskStore.values().stream()
                .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()))
                .toList());
        when(taskRepo.findByAssignedToAndIsDeletedFalse(any(Employee.class))).thenAnswer(inv -> {
            Employee emp = inv.getArgument(0);
            return taskStore.values().stream()
                    .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()))
                    .filter(t -> t.getAssignedTo() != null && Objects.equals(t.getAssignedTo().getId(), emp.getId()))
                    .toList();
        });
        when(taskRepo.findByParentTaskAndIsDeletedFalse(any(Task.class))).thenAnswer(inv -> {
            Task parent = inv.getArgument(0);
            Long pid = parent != null ? parent.getId() : null;
            return taskStore.values().stream()
                    .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()))
                    .filter(t -> t.getParentTask() != null && Objects.equals(t.getParentTask().getId(), pid))
                    .toList();
        });
        when(taskRepo.findByParentTaskIdAndIsDeletedFalse(anyLong())).thenAnswer(inv -> {
            Long pid = inv.getArgument(0);
            return taskStore.values().stream()
                    .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()))
                    .filter(t -> t.getParentTask() != null && Objects.equals(t.getParentTask().getId(), pid))
                    .toList();
        });
        when(taskRepo.countActiveSubtasks(anyLong())).thenAnswer(inv -> {
            Long pid = inv.getArgument(0);
            return taskStore.values().stream()
                    .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()))
                    .filter(t -> t.getParentTask() != null && Objects.equals(t.getParentTask().getId(), pid))
                    .count();
        });
        when(taskRepo.countIncompleteSubtasks(anyLong(), any(TaskStatus.class))).thenAnswer(inv -> {
            Long pid = inv.getArgument(0);
            TaskStatus completedSt = inv.getArgument(1);
            return taskStore.values().stream()
                    .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()))
                    .filter(t -> t.getParentTask() != null && Objects.equals(t.getParentTask().getId(), pid))
                    .filter(t -> !Boolean.FALSE.equals(t.getIsMandatory()))
                    .filter(t -> t.getStatus() != TaskStatus.CANCELLED && t.getStatus() != TaskStatus.REJECTED)
                    .filter(t -> t.getStatus() != completedSt)
                    .count();
        });
        when(taskRepo.countSubtasksByParentIds(anyList())).thenAnswer(inv -> {
            List<Long> pids = inv.getArgument(0);
            List<Object[]> rows = new ArrayList<>();
            for (Long pid : pids) {
                List<Task> subs = taskStore.values().stream()
                        .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()))
                        .filter(t -> t.getParentTask() != null && Objects.equals(t.getParentTask().getId(), pid))
                        .toList();
                long total = subs.size();
                long completed = subs.stream().filter(s -> s.getStatus() == TaskStatus.COMPLETED).count();
                if (total > 0) rows.add(new Object[]{pid, total, completed});
            }
            return rows;
        });
        when(taskRepo.findOverdueTasks()).thenAnswer(inv -> {
            LocalDateTime now = LocalDateTime.now();
            return taskStore.values().stream()
                    .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()))
                    .filter(t -> t.getStatus() != null && !t.getStatus().isClosedOrNonActionable())
                    .filter(t -> t.getDueDate() != null && t.getDueDate().isBefore(now))
                    .toList();
        });

        assignmentRepo = mock(TaskAssignmentRepository.class);
        when(assignmentRepo.save(any(TaskAssignment.class))).thenAnswer(inv -> saveAssignment(inv.getArgument(0)));
        when(assignmentRepo.saveAll(anyIterable())).thenAnswer(inv -> {
            List<TaskAssignment> saved = new ArrayList<>();
            for (TaskAssignment ta : inv.<Iterable<TaskAssignment>>getArgument(0)) {
                saved.add(saveAssignment(ta));
            }
            return saved;
        });
        when(assignmentRepo.findByTask_IdAndIsActiveTrueOrderByIsPrimaryDescAssignedAtAsc(anyLong())).thenAnswer(inv -> {
            Long tid = inv.getArgument(0);
            return assignmentStore.values().stream()
                    .filter(a -> Boolean.TRUE.equals(a.getIsActive()))
                    .filter(a -> a.getTask() != null && Objects.equals(a.getTask().getId(), tid))
                    .toList();
        });
        when(assignmentRepo.findByTask_IdInAndIsActiveTrue(anyList())).thenAnswer(inv -> {
            List<Long> tids = inv.getArgument(0);
            return assignmentStore.values().stream()
                    .filter(a -> Boolean.TRUE.equals(a.getIsActive()))
                    .filter(a -> a.getTask() != null && tids.contains(a.getTask().getId()))
                    .toList();
        });
        when(assignmentRepo.findByTask_IdAndAssignee_IdAndIsActiveTrue(anyLong(), anyLong())).thenAnswer(inv -> {
            Long tid = inv.getArgument(0);
            Long eid = inv.getArgument(1);
            List<TaskAssignment> matches = assignmentStore.values().stream()
                    .filter(a -> Boolean.TRUE.equals(a.getIsActive()))
                    .filter(a -> a.getTask() != null && Objects.equals(a.getTask().getId(), tid))
                    .filter(a -> a.getAssignee() != null && Objects.equals(a.getAssignee().getId(), eid))
                    .toList();
            if (matches.size() > 1) {
                throw new org.springframework.dao.IncorrectResultSizeDataAccessException(1, matches.size());
            }
            return matches.stream().findFirst();
        });
        when(assignmentRepo.findFirstByTask_IdAndAssignee_IdAndIsActiveTrueOrderByIsPrimaryDescIdAsc(anyLong(), anyLong())).thenAnswer(inv -> {
            Long tid = inv.getArgument(0);
            Long eid = inv.getArgument(1);
            return assignmentStore.values().stream()
                    .filter(a -> Boolean.TRUE.equals(a.getIsActive()))
                    .filter(a -> a.getTask() != null && Objects.equals(a.getTask().getId(), tid))
                    .filter(a -> a.getAssignee() != null && Objects.equals(a.getAssignee().getId(), eid))
                    .sorted(Comparator.comparing((TaskAssignment a) -> !Boolean.TRUE.equals(a.getIsPrimary()))
                            .thenComparing(TaskAssignment::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                    .findFirst();
        });
        when(assignmentRepo.findActiveWithTaskByAssigneeId(anyLong())).thenAnswer(inv -> {
            Long eid = inv.getArgument(0);
            return assignmentStore.values().stream()
                    .filter(a -> Boolean.TRUE.equals(a.getIsActive()))
                    .filter(a -> a.getAssignee() != null && Objects.equals(a.getAssignee().getId(), eid))
                    .filter(a -> a.getTask() != null && !Boolean.TRUE.equals(a.getTask().getIsDeleted()))
                    .toList();
        });

        submissionRepo = mock(TaskSubmissionRepository.class);
        when(submissionRepo.save(any(TaskSubmission.class))).thenAnswer(inv -> saveSubmission(inv.getArgument(0)));
        when(submissionRepo.saveAll(anyIterable())).thenAnswer(inv -> {
            List<TaskSubmission> saved = new ArrayList<>();
            for (TaskSubmission s : inv.<Iterable<TaskSubmission>>getArgument(0)) {
                saved.add(saveSubmission(s));
            }
            return saved;
        });
        when(submissionRepo.findById(anyLong())).thenAnswer(inv -> Optional.ofNullable(submissionStore.get(inv.<Long>getArgument(0))));
        when(submissionRepo.findByIdForUpdate(anyLong())).thenAnswer(inv -> Optional.ofNullable(submissionStore.get(inv.<Long>getArgument(0))));
        when(submissionRepo.findByTaskOrderBySubmittedAtDesc(any(Task.class))).thenAnswer(inv -> {
            Task task = inv.getArgument(0);
            Long tid = task != null ? task.getId() : null;
            return submissionStore.values().stream()
                    .filter(s -> s.getTask() != null && Objects.equals(s.getTask().getId(), tid))
                    .sorted(Comparator.comparing(TaskSubmission::getSubmittedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                    .toList();
        });
        when(submissionRepo.findDailyReportsByTaskId(anyLong())).thenAnswer(inv -> {
            Long tid = inv.getArgument(0);
            return submissionStore.values().stream()
                    .filter(s -> !Boolean.TRUE.equals(s.getFinalSubmission()))
                    .filter(s -> s.getTask() != null && Objects.equals(s.getTask().getId(), tid))
                    .sorted(Comparator.comparing(TaskSubmission::getId, Comparator.reverseOrder()))
                    .toList();
        });
        when(submissionRepo.findAllActiveDailyReports()).thenAnswer(inv -> submissionStore.values().stream()
                .filter(s -> !Boolean.TRUE.equals(s.getFinalSubmission()))
                .sorted(Comparator.comparing(TaskSubmission::getId, Comparator.reverseOrder()))
                .toList());
        when(submissionRepo.findAllActiveSubmissionsWithDetails()).thenAnswer(inv -> submissionStore.values().stream()
                .sorted(Comparator.comparing(TaskSubmission::getId, Comparator.reverseOrder()))
                .toList());
        when(submissionRepo.findAllActiveBySubmittedById(anyLong())).thenAnswer(inv -> {
            Long eid = inv.getArgument(0);
            return submissionStore.values().stream()
                    .filter(s -> s.getSubmittedBy() != null && Objects.equals(s.getSubmittedBy().getId(), eid))
                    .sorted(Comparator.comparing(TaskSubmission::getId, Comparator.reverseOrder()))
                    .toList();
        });
        when(submissionRepo.findDailyReportsForEmployeeAndDate(anyLong(), anyLong(), any(LocalDate.class))).thenAnswer(inv -> {
            Long tid = inv.getArgument(0);
            Long eid = inv.getArgument(1);
            LocalDate wd = inv.getArgument(2);
            return submissionStore.values().stream()
                    .filter(s -> !Boolean.TRUE.equals(s.getFinalSubmission()))
                    .filter(s -> s.getTask() != null && Objects.equals(s.getTask().getId(), tid))
                    .filter(s -> s.getSubmittedBy() != null && Objects.equals(s.getSubmittedBy().getId(), eid))
                    .filter(s -> Objects.equals(s.getWorkDate() != null ? s.getWorkDate() : s.getSubmissionDate(), wd))
                    .sorted(Comparator.comparing(TaskSubmission::getId, Comparator.reverseOrder()))
                    .toList();
        });
        when(submissionRepo.findAllWithTaskByIdIn(anyCollection())).thenAnswer(inv -> {
            Collection<Long> ids = inv.getArgument(0);
            return submissionStore.values().stream()
                    .filter(s -> ids.contains(s.getId()))
                    .toList();
        });
        when(submissionRepo.clearParentSubmissionRefs(anyCollection())).thenAnswer(inv -> {
            Collection<Long> ids = inv.getArgument(0);
            int c = 0;
            for (TaskSubmission s : submissionStore.values()) {
                if (s.getParentSubmissionId() != null && ids.contains(s.getParentSubmissionId())) {
                    s.setParentSubmissionId(null);
                    c++;
                }
            }
            return c;
        });
        when(submissionRepo.deleteByIdInPhysical(anyCollection())).thenAnswer(inv -> {
            Collection<Long> ids = inv.getArgument(0);
            int before = submissionStore.size();
            ids.forEach(submissionStore::remove);
            return before - submissionStore.size();
        });
        when(submissionRepo.countReportMetricsByTaskIds(anyCollection())).thenAnswer(inv -> {
            Collection<Long> tids = inv.getArgument(0);
            long total = submissionStore.values().stream()
                    .filter(s -> !Boolean.TRUE.equals(s.getIsDraft()))
                    .filter(s -> s.getTask() != null && tids.contains(s.getTask().getId()))
                    .count();
            long pending = submissionStore.values().stream()
                    .filter(s -> !Boolean.TRUE.equals(s.getIsDraft()))
                    .filter(s -> s.getStatus() == SubmissionStatus.SUBMITTED)
                    .filter(s -> s.getTask() != null && tids.contains(s.getTask().getId()))
                    .count();
            return new Object[]{total, pending};
        });

        dependencyRepo = mock(TaskDependencyRepository.class);
        when(dependencyRepo.save(any(TaskDependency.class))).thenAnswer(inv -> {
            TaskDependency d = inv.getArgument(0);
            if (d.getId() == null) d.setId(depSeq.getAndIncrement());
            dependencyStore.put(d.getId(), d);
            return d;
        });
        when(dependencyRepo.existsByTask_IdAndDependsOnTask_Id(anyLong(), anyLong())).thenAnswer(inv -> {
            Long tid = inv.getArgument(0);
            Long did = inv.getArgument(1);
            return dependencyStore.values().stream()
                    .anyMatch(d -> Objects.equals(d.getTask().getId(), tid) && Objects.equals(d.getDependsOnTask().getId(), did));
        });
        when(dependencyRepo.findActiveByTaskId(anyLong())).thenAnswer(inv -> {
            Long tid = inv.getArgument(0);
            return dependencyStore.values().stream()
                    .filter(d -> Objects.equals(d.getTask().getId(), tid))
                    .toList();
        });
        when(dependencyRepo.findByTask(any(Task.class))).thenAnswer(inv -> {
            Task t = inv.getArgument(0);
            return dependencyStore.values().stream()
                    .filter(d -> Objects.equals(d.getTask().getId(), t.getId()))
                    .toList();
        });
        when(dependencyRepo.findAll()).thenAnswer(inv -> new ArrayList<>(dependencyStore.values()));

        reviewRepo = mock(PerformanceReviewRepository.class);
        when(reviewRepo.save(any(PerformanceReview.class))).thenAnswer(inv -> {
            PerformanceReview r = inv.getArgument(0);
            if (r.getId() == null) r.setId(revSeq.getAndIncrement());
            reviewStore.put(r.getId(), r);
            return r;
        });
        when(reviewRepo.findActiveByEmployeeId(anyLong())).thenAnswer(inv -> {
            Long eid = inv.getArgument(0);
            return reviewStore.values().stream()
                    .filter(r -> !Boolean.TRUE.equals(r.getIsDeleted()))
                    .filter(r -> r.getEmployee() != null && Objects.equals(r.getEmployee().getId(), eid))
                    .toList();
        });
        when(reviewRepo.findActiveWithEmployee()).thenAnswer(inv -> reviewStore.values().stream()
                .filter(r -> !Boolean.TRUE.equals(r.getIsDeleted()))
                .toList());
        when(reviewRepo.findByIsDeletedFalse()).thenAnswer(inv -> reviewStore.values().stream()
                .filter(r -> !Boolean.TRUE.equals(r.getIsDeleted()))
                .toList());

        policyRepo = mock(PerformanceScoringPolicyRepository.class);
        when(policyRepo.findFirstByOrderByIdAsc()).thenAnswer(inv -> policyStore.values().stream().findFirst());
        when(policyRepo.save(any(PerformanceScoringPolicy.class))).thenAnswer(inv -> {
            PerformanceScoringPolicy p = inv.getArgument(0);
            if (p.getId() == null) p.setId(polSeq.getAndIncrement());
            policyStore.put(p.getId(), p);
            return p;
        });

        contributionRepo = mock(PerformanceTaskContributionRepository.class);
        when(contributionRepo.saveAll(anyIterable())).thenAnswer(inv -> {
            List<PerformanceTaskContribution> saved = new ArrayList<>();
            for (PerformanceTaskContribution c : inv.<Iterable<PerformanceTaskContribution>>getArgument(0)) {
                if (c.getId() == null) c.setId(contribSeq.getAndIncrement());
                saved.add(c);
            }
            contributionStore.addAll(saved);
            return saved;
        });
        doAnswer(inv -> {
            Long rid = inv.getArgument(0);
            contributionStore.removeIf(c -> c.getPerformanceReview() != null && Objects.equals(c.getPerformanceReview().getId(), rid));
            return contributionStore.size();
        }).when(contributionRepo).deleteByPerformanceReviewId(anyLong());

        leaveRepo = mock(LeaveRepository.class);
        when(leaveRepo.findByEmployeeAndStartDateLessThanEqualAndEndDateGreaterThanEqual(any(), any(), any()))
                .thenReturn(List.of());
        when(leaveRepo.findApprovedOverlappingLeavesForEmployees(anySet(), any(), any(), any()))
                .thenReturn(List.of());

        attendancePolicyRepo = mock(AttendancePolicyRepository.class);
        AttendancePolicy defaultPol = new AttendancePolicy();
        defaultPol.setIsActive(true);
        when(attendancePolicyRepo.findFirstByIsActiveTrueOrderByIdDesc()).thenReturn(Optional.of(defaultPol));

        calendarSupport = mock(AttendanceCalendarSupport.class);
        when(calendarSupport.fetchActiveHolidays(any(LocalDate.class), any(LocalDate.class))).thenReturn(List.of());
        when(calendarSupport.isHolidayForEmployee(any(Employee.class), any(LocalDate.class))).thenReturn(false);
        when(calendarSupport.isWeeklyOff(any(LocalDate.class), any(), any(Employee.class))).thenAnswer(inv -> {
            LocalDate d = inv.getArgument(0);
            return d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY;
        });
        when(calendarSupport.getApprovedLeaves(any(Employee.class), any(LocalDate.class), any(LocalDate.class)))
                .thenAnswer(inv -> {
                    Employee e = inv.getArgument(0);
                    LocalDate start = inv.getArgument(1);
                    LocalDate end = inv.getArgument(2);
                    return leaveStore.stream()
                            .filter(l -> l.getEmployee() != null && Objects.equals(l.getEmployee().getId(), e.getId()))
                            .filter(l -> l.getStatus() == LeaveStatus.APPROVED)
                            .filter(l -> !l.getStartDate().isAfter(end) && !l.getEndDate().isBefore(start))
                            .toList();
                });
        when(calendarSupport.indexApprovedLeavesByDate(anyList(), any(LocalDate.class), any(LocalDate.class)))
                .thenAnswer(inv -> {
                    List<Leave> leaves = inv.getArgument(0);
                    LocalDate start = inv.getArgument(1);
                    LocalDate end = inv.getArgument(2);
                    Map<LocalDate, Leave> map = new LinkedHashMap<>();
                    for (Leave l : leaves) {
                        LocalDate cur = l.getStartDate().isBefore(start) ? start : l.getStartDate();
                        LocalDate lim = l.getEndDate().isAfter(end) ? end : l.getEndDate();
                        while (!cur.isAfter(lim)) {
                            map.putIfAbsent(cur, l);
                            cur = cur.plusDays(1);
                        }
                    }
                    return map;
                });

        activityLogRepo = mock(TaskActivityLogRepository.class);
        when(activityLogRepo.findAllByOrderByCreatedAtDescIdDesc(any())).thenReturn(List.of());
        notificationRepo = mock(TaskNotificationRepository.class);
        commentRepo = mock(TaskCommentRepository.class);
        when(commentRepo.countActiveByTaskIds(anyList())).thenReturn(List.of());
    }

    private Task saveTask(Task t) {
        if (t.getId() == null) t.setId(taskSeq.getAndIncrement());
        if (t.getTaskCode() == null) t.setTaskCode(String.format("TSK-%04d", t.getId()));
        if (t.getCreatedAt() == null) t.setCreatedAt(LocalDateTime.now());
        taskStore.put(t.getId(), t);
        return t;
    }

    private TaskAssignment saveAssignment(TaskAssignment a) {
        if (a.getId() == null) a.setId(assignSeq.getAndIncrement());
        assignmentStore.put(a.getId(), a);
        return a;
    }

    private TaskSubmission saveSubmission(TaskSubmission s) {
        if (s.getId() == null) s.setId(subSeq.getAndIncrement());
        if (s.getSubmittedAt() == null) s.setSubmittedAt(LocalDateTime.now());
        submissionStore.put(s.getId(), s);
        return s;
    }

    private void wireUseCases() {
        scope = new AccessScopeService(employeeRepo, assignmentRepo, false);
        assignmentSync = new TaskAssignmentSyncService(assignmentRepo);
        calendarPolicyService = new TaskCalendarPolicyService(attendancePolicyRepo, calendarSupport, null);
        TaskLeaveOverlapValidator leaveValidator = new TaskLeaveOverlapValidator(leaveRepo);
        TaskActivityService activityService = mock(TaskActivityService.class);
        TaskNotificationService notificationService = mock(TaskNotificationService.class);
        FileStorageService storage = mock(FileStorageService.class);
        EntityManager entityManager = mock(EntityManager.class);

        performanceService = new TaskPerformanceService(
                employeeRepo, taskRepo, assignmentRepo, submissionRepo, reviewRepo,
                policyRepo, contributionRepo, calendarPolicyService);

        createTaskUseCase = new CreateTaskUseCase(
                taskRepo, employeeRepo, departmentRepo, branchRepo, scope, leaveValidator,
                assignmentRepo, assignmentSync, activityService, notificationService, commentRepo, performanceService);

        bulkCreateTasksUseCase = new BulkCreateTasksUseCase(
                taskRepo, scope, createTaskUseCase, leaveValidator);

        bulkAssignTasksUseCase = new BulkAssignTasksUseCase(
                taskRepo, scope, createTaskUseCase, leaveValidator, assignmentSync,
                activityService, notificationService, performanceService);

        dependencyUseCase = new AddTaskDependencyUseCase(taskRepo, dependencyRepo, scope);

        statusUseCase = new UpdateTaskStatusUseCase(
                taskRepo, scope, createTaskUseCase, assignmentSync, activityService,
                notificationService, performanceService, dependencyUseCase, submissionRepo);

        deleteTaskUseCase = new DeleteTaskUseCase(
                taskRepo, scope, createTaskUseCase, assignmentSync, activityService,
                submissionRepo, storage, entityManager, new ObjectMapper(), performanceService);

        dailyReportService = new TaskDailyReportService(
                taskRepo, submissionRepo, scope, activityService, notificationService,
                assignmentSync, createTaskUseCase, storage, entityManager, assignmentRepo, performanceService);

        submissionsMapper = new GetTaskSubmissionsUseCase(taskRepo, submissionRepo, scope, storage, dailyReportService);

        submitProofUseCase = new SubmitTaskProofUseCase(
                taskRepo, submissionRepo, scope, storage, submissionsMapper,
                assignmentSync, activityService, notificationService, assignmentRepo);

        reviewSubmissionUseCase = new ReviewSubmissionUseCase(
                submissionRepo, taskRepo, scope, submissionsMapper, createTaskUseCase,
                assignmentSync, activityService, notificationService, performanceService, dependencyUseCase);

        getAllTasksUseCase = new GetAllTasksUseCase(taskRepo, createTaskUseCase, scope, assignmentRepo);
        dashboardService = new TaskDashboardService(
                taskRepo, scope, createTaskUseCase, assignmentRepo, activityLogRepo, notificationRepo, submissionRepo);

        perfListUseCase = new GetPerformanceListUseCase(reviewRepo, scope, contributionRepo);
        perfStatsUseCase = new GetPerformanceStatsUseCase(reviewRepo, perfListUseCase);
        startReviewUseCase = new StartReviewUseCase(reviewRepo, employeeRepo, perfListUseCase, scope, performanceService);
        assignableEmployeesUseCase = new GetAssignableEmployeesUseCase(scope, employeeRepo, taskRepo);
    }

    // ─────────────────────────────────────────────────────────────────────
    // TEST 1: Empty State Verification
    // ─────────────────────────────────────────────────────────────────────
    @Test
    @DisplayName("TEST 1: Empty DB shows zero tasks, zero reports, zero reviews, NO_EVALUATION_DATA")
    void test1_emptyDatabaseState() {
        TaskDashboardOverviewResponse overview = dashboardService.getOverview(admin.getEmail(), null, null, null, false, 10, 14);
        assertEquals(0L, overview.getSummary().getTotalTasks());
        assertEquals(0L, overview.getSummary().getCompletedTasks());
        assertEquals(0L, overview.getSummary().getPendingDailyReports());
        assertEquals(0L, overview.getSummary().getDailyReports());

        TaskPerformanceSummaryDto perf = performanceService.calculateEmployeeSummary(emp1.getId(), null, null);
        assertFalse(perf.isHasEvaluationData());
        assertEquals("NO_EVALUATION_DATA", perf.getCalculationStatus());
        assertNull(perf.getCompositeScore());
        assertEquals(0, perf.getTotalAssignedTasks());

        PerformanceStatsResponse stats = perfStatsUseCase.execute(admin.getEmail());
        assertFalse(Boolean.TRUE.equals(stats.getHasEvaluationData()));
        assertEquals(0, stats.getCompletedReviews());
    }

    // ─────────────────────────────────────────────────────────────────────
    // TEST 2 & TEST 3: Admin Bulk Creates 5 Tasks + Assigns + Role Visibility
    // ─────────────────────────────────────────────────────────────────────
    @Test
    @DisplayName("TEST 2 & 3: Admin creates 5 tasks, assigns to different employees, role visibility holds")
    void test2And3_bulkCreate5TasksAssignAndRoleVisibility() {
        BulkTaskCreateRequest bulkReq = new BulkTaskCreateRequest();
        bulkReq.setSaveAsDraft(true);
        List<TaskCreateRequest> items = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            TaskCreateRequest item = new TaskCreateRequest();
            item.setTitle("Task " + i);
            item.setPriority("HIGH");
            item.setDepartmentId(engDept.getId());
            item.setBranchId(hqBranch.getId());
            item.setStartDate(LocalDateTime.now().minusDays(1));
            item.setDueDate(LocalDateTime.now().plusDays(5));
            items.add(item);
        }
        bulkReq.setTasks(items);

        BulkTaskResponse created = bulkCreateTasksUseCase.execute(bulkReq, manager.getEmail());
        assertEquals(5, created.getCreatedCount());
        assertEquals(5, taskStore.size());

        // Manager assigns tasks 1-3 to emp1 and tasks 4-5 to emp2 via BulkAssignTasksUseCase
        List<Long> ids = created.getTasks().stream().map(TaskResponse::getId).toList();
        BulkTaskAssignRequest assignReq = new BulkTaskAssignRequest();
        assignReq.setAssignmentMode("INDIVIDUAL");
        assignReq.setAssignments(List.of(
                mapping(ids.get(0), emp1.getId()),
                mapping(ids.get(1), emp1.getId()),
                mapping(ids.get(2), emp1.getId()),
                mapping(ids.get(3), emp2.getId()),
                mapping(ids.get(4), emp2.getId())
        ));
        BulkTaskResponse assigned = bulkAssignTasksUseCase.execute(assignReq, manager.getEmail());
        assertEquals(5, assigned.getCreatedCount());

        // Role visibility: emp1 sees 3 tasks, emp2 sees 2 tasks, manager/admin/hr see all 5
        assertEquals(3, getAllTasksUseCase.execute(emp1.getEmail()).size());
        assertEquals(2, getAllTasksUseCase.execute(emp2.getEmail()).size());
        assertEquals(5, getAllTasksUseCase.execute(manager.getEmail()).size());
        assertEquals(5, getAllTasksUseCase.execute(hr.getEmail()).size());
        assertEquals(5, getAllTasksUseCase.execute(admin.getEmail()).size());
    }

    // ─────────────────────────────────────────────────────────────────────
    // TEST 4, 5, 6, 7, 8, 9, 11, 12, 13: Full Daily Report -> Review -> Performance Flow
    // ─────────────────────────────────────────────────────────────────────
    @Test
    @DisplayName("TEST 4-9, 11-13: Progress separation, change request & resubmit, 2/5 completion=40%, duplicate conflict, reopen, delete report")
    void test4To9And11To13_fullWorkflowAndPerformanceIntegration() {
        // Admin creates 5 tasks directly assigned to emp1
        List<TaskResponse> tasks = createFiveTasksForEmployee(emp1);
        TaskResponse t1 = tasks.get(0);
        TaskResponse t2 = tasks.get(1);

        // Start Review record for emp1 so live recalculations sync PerformanceReview too
        StartReviewRequest revReq = new StartReviewRequest();
        revReq.setEmployeeId(emp1.getId());
        revReq.setReviewCycle("Q4 2026");
        revReq.setPeriodStart(LocalDate.now().minusDays(30));
        revReq.setPeriodEnd(LocalDate.now().plusDays(14));
        PerformanceResponse reviewRecord = startReviewUseCase.execute(revReq, manager.getEmail());
        assertNotNull(reviewRecord.getId());

        // TEST 4: Emp1 accepts t1 and submits 30% daily report on Day 1 (yesterday)
        statusUseCase.accept(t1.getId(), emp1.getEmail());
        LocalDate day1 = LocalDate.now().minusDays(1);
        TaskDailyReportRequest day1Req = dailyReq(day1, 30, 3.0, "Implemented backend API", null);
        TaskDailyReportResponse r30 = dailyReportService.create(t1.getId(), day1Req, emp1.getEmail());
        assertEquals(30, r30.getCompletionPercentage());
        assertEquals(0, taskStore.get(t1.getId()).getApprovedProgress());
        assertEquals(0, taskStore.get(t1.getId()).getProgress());
        assertEquals(30, taskStore.get(t1.getId()).getReportedProgress());

        // TEST 5: Manager approves 30%
        TaskDailyReportReviewRequest approve30 = reviewReq(true, "APPROVED", "Good start", "MEDIUM", 2);
        dailyReportService.review(r30.getId(), approve30, manager.getEmail());
        assertEquals(30, taskStore.get(t1.getId()).getApprovedProgress());
        assertEquals(30, taskStore.get(t1.getId()).getProgress());

        // TEST 11: Duplicate approval on r30 throws 409 CONFLICT and does not double-count
        ResponseStatusException dupEx = assertThrows(ResponseStatusException.class,
                () -> dailyReportService.review(r30.getId(), approve30, manager.getEmail()));
        assertEquals(HttpStatus.CONFLICT, dupEx.getStatusCode());

        // TEST 6: Emp1 submits 70% on day2 (today) -> Manager requests changes -> approved stays 30%
        LocalDate day2 = LocalDate.now();
        TaskDailyReportResponse r70 = dailyReportService.create(t1.getId(), dailyReq(day2, 70, 4.0, "First draft UI", null), emp1.getEmail());
        dailyReportService.review(r70.getId(), reviewReq(false, "CHANGES_REQUESTED", "Fix validation checks", "LOW", 1), manager.getEmail());
        assertEquals(30, taskStore.get(t1.getId()).getApprovedProgress());
        assertEquals(30, taskStore.get(t1.getId()).getProgress());

        // TEST 7: Emp1 resubmits 60% on day2 -> revisionNo == 2 -> Manager approves -> approved becomes 60%
        TaskDailyReportResponse r60 = dailyReportService.create(t1.getId(), dailyReq(day2, 60, 4.5, "Fixed validation checks", null), emp1.getEmail());
        assertEquals(2, r60.getRevisionNumber());
        dailyReportService.review(r60.getId(), reviewReq(true, "APPROVED", "Clean fix", "HIGH", 3), manager.getEmail());
        assertEquals(60, taskStore.get(t1.getId()).getApprovedProgress());
        assertEquals(60, taskStore.get(t1.getId()).getProgress());

        // TEST 8: Emp1 submits final proof 100% -> Manager approves -> Task COMPLETED + performance updated
        SubmitProofRequest proofReq = new SubmitProofRequest();
        proofReq.setProgress(100);
        proofReq.setHoursSpent(2.0);
        proofReq.setProofLink("https://github.com/hrms/pr/101");
        proofReq.setNote("All unit tests pass");
        proofReq.setFinalSubmission(true);
        SubmissionResponse finalSub = submitProofUseCase.execute(t1.getId(), proofReq, emp1.getEmail());
        assertEquals(TaskStatus.IN_REVIEW.name(), taskStore.get(t1.getId()).getStatus().name());
        assertEquals(60, taskStore.get(t1.getId()).getApprovedProgress()); // Still 60 until approved!

        ReviewSubmissionRequest finalRev = new ReviewSubmissionRequest();
        finalRev.setApproved(true);
        finalRev.setRating("HIGH");
        finalRev.setRatingScore(3);
        finalRev.setComment("Completed cleanly");
        reviewSubmissionUseCase.execute(finalSub.getId(), finalRev, manager.getEmail());
        assertEquals(TaskStatus.COMPLETED, taskStore.get(t1.getId()).getStatus());
        assertEquals(100, taskStore.get(t1.getId()).getApprovedProgress());

        // TEST 9: Complete second task (t2) -> 2 / 5 tasks = 40.0%
        statusUseCase.accept(t2.getId(), emp1.getEmail());
        statusUseCase.submitForReview(t2.getId(), actionReq(100, "Done with t2"), emp1.getEmail());
        statusUseCase.approve(t2.getId(), actionReq(100, "Verified"), manager.getEmail());
        assertEquals(TaskStatus.COMPLETED, taskStore.get(t2.getId()).getStatus());

        TaskPerformanceSummaryDto perf40 = performanceService.calculateEmployeeSummary(emp1.getId(), null, null);
        assertEquals(5, perf40.getEligibleTasks());
        assertEquals(2, perf40.getCompletedTasks());
        assertEquals(40.0, perf40.getTaskCompletionRate());
        assertEquals(100.0, perf40.getOnTimeDeliveryRate());
        // Daily report threads: day1 approved, day2 approved => 2/2 reviewed = 100%
        assertEquals(2, perf40.getDailyReportsSubmitted());
        assertEquals(2, perf40.getDailyReportsApproved());
        assertEquals(100.0, perf40.getReportApprovalRate());

        TaskDashboardOverviewResponse dash40 = dashboardService.getOverview(admin.getEmail(), null, null, null, false, 10, 14);
        assertEquals(5L, dash40.getSummary().getTotalTasks());
        assertEquals(2L, dash40.getSummary().getCompletedTasks());
        assertEquals(40, dash40.getSummary().getCompletionPercentage());

        // TEST 12: Reopen t2 -> drops completed from 2 to 1 (20%), restores when finalized=false
        statusUseCase.reopen(t2.getId(), actionReq(null, "Regression found"), manager.getEmail());
        assertEquals(TaskStatus.IN_PROGRESS, taskStore.get(t2.getId()).getStatus());
        assertEquals(1, taskStore.get(t2.getId()).getReopenedCount());
        TaskPerformanceSummaryDto perf20 = performanceService.calculateEmployeeSummary(emp1.getId(), null, null);
        assertEquals(1, perf20.getCompletedTasks());
        assertEquals(20.0, perf20.getTaskCompletionRate());

        // Finalized historical review is preserved even if tasks change afterwards
        PerformanceReview finalizedHistorical = reviewStore.get(reviewRecord.getId());
        finalizedHistorical.setIsFinalized(true);
        BigDecimal frozenRate = finalizedHistorical.getTaskCompletionRate();
        statusUseCase.submitForReview(t2.getId(), actionReq(100, "Fixed regression"), emp1.getEmail());
        statusUseCase.approve(t2.getId(), actionReq(100, "Re-verified"), manager.getEmail());
        assertEquals(frozenRate, reviewStore.get(reviewRecord.getId()).getTaskCompletionRate());

        // TEST 13: Create task t6, approve daily 25% -> then approve 55% -> Admin deletes 55% report -> approvedProgress restores to 25%!
        TaskResponse t6 = createSingleTask("Delete Report Test", emp2, null, null);
        statusUseCase.accept(t6.getId(), emp2.getEmail());
        TaskDailyReportResponse r25 = dailyReportService.create(t6.getId(), dailyReq(LocalDate.now().minusDays(1), 25, 2.0, "Step 1", null), emp2.getEmail());
        dailyReportService.review(r25.getId(), reviewReq(true, "APPROVED", "OK", "MEDIUM", 2), manager.getEmail());
        assertEquals(25, taskStore.get(t6.getId()).getApprovedProgress());

        TaskDailyReportResponse r55 = dailyReportService.create(t6.getId(), dailyReq(LocalDate.now(), 55, 2.5, "Step 2", null), emp2.getEmail());
        dailyReportService.review(r55.getId(), reviewReq(true, "APPROVED", "OK", "MEDIUM", 2), manager.getEmail());
        assertEquals(55, taskStore.get(t6.getId()).getApprovedProgress());

        dailyReportService.deleteReport(r55.getId(), admin.getEmail());
        assertFalse(submissionStore.containsKey(r55.getId()));
        assertEquals(25, taskStore.get(t6.getId()).getApprovedProgress());
        assertEquals(25, taskStore.get(t6.getId()).getProgress());
    }

    // ─────────────────────────────────────────────────────────────────────
    // TEST 10: Subtask Rollup (100, 50, 0, 50 -> 50%), Mandatory Block & Circular Guard
    // ─────────────────────────────────────────────────────────────────────
    @Test
    @DisplayName("TEST 10: 4 equal-weight subtasks (100,50,0,50 -> 50% parent), mandatory block & cycle guard")
    void test10_subtasksRollupAndGuards() {
        TaskResponse parent = createSingleTask("Parent Feature", manager, null, null);
        TaskResponse s1 = createSingleTask("Sub A", emp1, parent.getId(), null);
        TaskResponse s2 = createSingleTask("Sub B", emp1, parent.getId(), null);
        TaskResponse s3 = createSingleTask("Sub C", emp2, parent.getId(), null);
        TaskResponse s4 = createSingleTask("Sub D", emp2, parent.getId(), null);

        // Set approved progresses: 100%, 50%, 0%, 50% -> average = 50%
        statusUseCase.accept(s1.getId(), emp1.getEmail());
        statusUseCase.submitForReview(s1.getId(), actionReq(100, "Done A"), emp1.getEmail());
        statusUseCase.approve(s1.getId(), actionReq(100, "Approved A"), manager.getEmail());

        statusUseCase.accept(s2.getId(), emp1.getEmail());
        TaskDailyReportResponse s2Rep = dailyReportService.create(s2.getId(), dailyReq(LocalDate.now(), 50, 2.0, "Half B", null), emp1.getEmail());
        dailyReportService.review(s2Rep.getId(), reviewReq(true, "APPROVED", "Half OK", "MEDIUM", 2), manager.getEmail());

        statusUseCase.accept(s4.getId(), emp2.getEmail());
        TaskDailyReportResponse s4Rep = dailyReportService.create(s4.getId(), dailyReq(LocalDate.now(), 50, 2.0, "Half D", null), emp2.getEmail());
        dailyReportService.review(s4Rep.getId(), reviewReq(true, "APPROVED", "Half OK", "MEDIUM", 2), manager.getEmail());

        assertEquals(50, taskStore.get(parent.getId()).getApprovedProgress());
        assertEquals(50, taskStore.get(parent.getId()).getProgress());

        // Parent cannot be marked COMPLETED while mandatory subtasks remain incomplete
        statusUseCase.accept(parent.getId(), manager.getEmail());
        statusUseCase.submitForReview(parent.getId(), actionReq(50, "Try finish early"), manager.getEmail());
        ResponseStatusException blocked = assertThrows(ResponseStatusException.class,
                () -> statusUseCase.approve(parent.getId(), actionReq(100, "Force"), admin.getEmail()));
        assertEquals(HttpStatus.CONFLICT, blocked.getStatusCode());

        // Circular dependency prevention: s1 -> s2 -> s1 must be rejected
        dependencyUseCase.addDependency(s1.getId(), s2.getId(), manager.getEmail());
        ResponseStatusException cycleEx = assertThrows(ResponseStatusException.class,
                () -> dependencyUseCase.addDependency(s2.getId(), s1.getId(), manager.getEmail()));
        assertEquals(HttpStatus.CONFLICT, cycleEx.getStatusCode());
    }

    // ─────────────────────────────────────────────────────────────────────
    // TEST 14: HR Read-Only & Ownership Checks
    // ─────────────────────────────────────────────────────────────────────
    @Test
    @DisplayName("TEST 14: HR read-only enforcement across task, report, and performance writes")
    void test14_hrReadOnlyAndAuthorization() {
        TaskResponse task = createSingleTask("Auth Guard Task", emp1, null, null);

        TaskCreateRequest createReq = new TaskCreateRequest();
        createReq.setTitle("HR Unauthorized");
        createReq.setAssignedToId(emp1.getId());
        createReq.setDueDate(LocalDateTime.now().plusDays(2));

        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> createTaskUseCase.execute(createReq, hr.getEmail())).getStatusCode());

        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> statusUseCase.cancel(task.getId(), actionReq(null, "HR cancel"), hr.getEmail())).getStatusCode());

        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> dailyReportService.create(task.getId(), dailyReq(LocalDate.now(), 20, 1.0, "HR log", null), hr.getEmail())).getStatusCode());

        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> deleteTaskUseCase.execute(task.getId(), hr.getEmail())).getStatusCode());

        StartReviewRequest revReq = new StartReviewRequest();
        revReq.setEmployeeId(emp1.getId());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> startReviewUseCase.execute(revReq, hr.getEmail())).getStatusCode());

        // HR CAN view performance summary & tasks read-only
        assertEquals(1, getAllTasksUseCase.execute(hr.getEmail()).size());
        assertNotNull(performanceService.calculateEmployeeSummary(emp1.getId(), null, null));

        // Manager cannot self-approve own task
        TaskResponse mgrTask = createSingleTask("Manager Own Task", manager, null, null);
        statusUseCase.accept(mgrTask.getId(), manager.getEmail());
        statusUseCase.submitForReview(mgrTask.getId(), actionReq(100, "Done"), manager.getEmail());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> statusUseCase.approve(mgrTask.getId(), actionReq(100, "Self approve"), manager.getEmail())).getStatusCode());
    }

    // ─────────────────────────────────────────────────────────────────────
    // TEST 15: Approved Leave & Weekend Reporting Consistency Rules
    // ─────────────────────────────────────────────────────────────────────
    @Test
    @DisplayName("TEST 15: Approved leave and weekends do not penalize reporting consistency")
    void test15_leaveAndWeekendNonPenalizingConsistency() {
        // Pick a known Monday-Friday 5-weekday range in past
        LocalDate monday = LocalDate.of(2026, 11, 2);   // Monday
        LocalDate tuesday = LocalDate.of(2026, 11, 3);  // Approved Leave!
        LocalDate wednesday = LocalDate.of(2026, 11, 4);
        LocalDate thursday = LocalDate.of(2026, 11, 5);
        LocalDate friday = LocalDate.of(2026, 11, 6);
        LocalDate sunday = LocalDate.of(2026, 11, 8);   // Weekend

        // Add approved leave for Tuesday 2026-11-03
        Leave leave = new Leave();
        leave.setEmployee(emp1);
        leave.setStartDate(tuesday);
        leave.setEndDate(tuesday);
        leave.setStatus(LeaveStatus.APPROVED);
        leave.setIsHalfDay(false);
        leaveStore.add(leave);

        TaskCreateRequest req = new TaskCreateRequest();
        req.setTitle("Leave Consistency Task");
        req.setAssignedToId(emp1.getId());
        req.setDepartmentId(engDept.getId());
        req.setBranchId(hqBranch.getId());
        req.setStartDate(monday.atStartOfDay());
        req.setDueDate(sunday.atTime(23, 59));
        TaskResponse task = createTaskUseCase.execute(req, manager.getEmail());
        statusUseCase.accept(task.getId(), emp1.getEmail());

        // Submit daily reports on the 4 working days (Mon, Wed, Thu, Fri) - skipping Tue (Leave) & Sat/Sun (Weekend)
        for (LocalDate d : List.of(monday, wednesday, thursday, friday)) {
            dailyReportService.create(task.getId(), dailyReq(d, 25, 4.0, "Work on " + d, null), emp1.getEmail());
        }

        TaskPerformanceSummaryDto summary = performanceService.calculateEmployeeSummary(emp1.getId(), monday, sunday);
        assertEquals(4, summary.getExpectedWorkingDays());
        assertEquals(4, summary.getActiveReportedDays());
        assertEquals(1, summary.getApprovedLeaveDaysExcluded());
        assertEquals(2, summary.getHolidayOrWeeklyOffDaysExcluded());
        assertEquals(100.0, summary.getReportingConsistencyRate());
    }

    // ─────────────────────────────────────────────────────────────────────
    // TEST 16: Strict Assignment Hierarchy (Admin->Manager, Subtask->Manager's Employees, Manager->Own Employees)
    // ─────────────────────────────────────────────────────────────────────
    @Test
    @DisplayName("TEST 16: Admin assigns tasks to Managers only, subtasks to that Manager's employees only; Manager assigns to own employees only")
    void test16_assignmentHierarchyRules() {
        // 1. Admin CANNOT assign top-level task directly to an Employee
        TaskCreateRequest directEmpReq = new TaskCreateRequest();
        directEmpReq.setTitle("Illegal Direct Emp Task");
        directEmpReq.setAssignedToId(emp1.getId());
        directEmpReq.setDepartmentId(engDept.getId());
        directEmpReq.setBranchId(hqBranch.getId());
        directEmpReq.setDueDate(LocalDateTime.now().plusDays(5));
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> createTaskUseCase.execute(directEmpReq, admin.getEmail())).getStatusCode());

        // 2. Admin CAN assign top-level task to Manager
        TaskResponse parentForMgr = createSingleTask("Mgr Sprint Epic", manager, null, null);
        assertEquals(manager.getId(), parentForMgr.getAssignedToId());

        // 3. Admin dropdown for top-level tasks lists ONLY Managers (never Employees)
        List<DepartmentAssigneesResponse> adminTopDropdown = assignableEmployeesUseCase.execute(admin.getEmail(), null, null);
        List<Long> adminTopIds = adminTopDropdown.stream()
                .flatMap(g -> g.getEmployees().stream())
                .map(AssigneeOptionResponse::getId)
                .toList();
        assertTrue(adminTopIds.contains(manager.getId()));
        assertTrue(adminTopIds.contains(otherManager.getId()));
        assertFalse(adminTopIds.contains(emp1.getId()));
        assertFalse(adminTopIds.contains(otherEmp.getId()));

        // 4. Admin dropdown for subtasks under parentForMgr lists Manager + Manager's employees ONLY (never otherManager/otherEmp)
        List<DepartmentAssigneesResponse> adminSubDropdown = assignableEmployeesUseCase.execute(admin.getEmail(), null, parentForMgr.getId());
        List<Long> adminSubIds = adminSubDropdown.stream()
                .flatMap(g -> g.getEmployees().stream())
                .map(AssigneeOptionResponse::getId)
                .toList();
        assertTrue(adminSubIds.contains(manager.getId()));
        assertTrue(adminSubIds.contains(emp1.getId()));
        assertTrue(adminSubIds.contains(emp2.getId()));
        assertFalse(adminSubIds.contains(otherManager.getId()));
        assertFalse(adminSubIds.contains(otherEmp.getId()));

        // 5. Admin CAN create subtask under parentForMgr for manager's direct employee emp1
        TaskResponse validSubtask = createTaskUseCase.execute(buildReq("Sub for Alice", emp1.getId(), parentForMgr.getId()), admin.getEmail());
        assertEquals(emp1.getId(), validSubtask.getAssignedToId());

        // 6. Admin CANNOT assign subtask under Manager 1's task to Other Manager's employee
        TaskCreateRequest wrongMgrEmpSub = buildReq("Wrong Manager Emp Sub", otherEmp.getId(), parentForMgr.getId());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> createTaskUseCase.execute(wrongMgrEmpSub, admin.getEmail())).getStatusCode());

        // 7. Manager CAN create subtask under parentForMgr (assigned to Manager by Admin) for Manager's own employee emp2
        TaskResponse mgrSubtask = createTaskUseCase.execute(buildReq("Mgr Sub for Bob", emp2.getId(), parentForMgr.getId()), manager.getEmail());
        assertEquals(emp2.getId(), mgrSubtask.getAssignedToId());

        // 8. Manager dropdown lists ONLY Manager's own direct-report Employees
        List<DepartmentAssigneesResponse> mgrDropdown = assignableEmployeesUseCase.execute(manager.getEmail(), null, null);
        List<Long> mgrIds = mgrDropdown.stream()
                .flatMap(g -> g.getEmployees().stream())
                .map(AssigneeOptionResponse::getId)
                .toList();
        assertEquals(Set.of(emp1.getId(), emp2.getId()), new HashSet<>(mgrIds));

        // 9. Manager CANNOT send task to another Manager, Admin, HR, or another Manager's employee
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> createTaskUseCase.execute(buildReq("Mgr to Other Emp", otherEmp.getId(), null), manager.getEmail())).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> createTaskUseCase.execute(buildReq("Mgr to Other Mgr", otherManager.getId(), null), manager.getEmail())).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> createTaskUseCase.execute(buildReq("Mgr to Admin", admin.getId(), null), manager.getEmail())).getStatusCode());
    }

    // ─────────────────────────────────────────────────────────────────────
    // TEST 17: Employee Actions Succeed With Active Review & Duplicate Active Assignment Rows
    // ─────────────────────────────────────────────────────────────────────
    @Test
    @DisplayName("TEST 17: Employee accept, daily report, and final submission succeed with existing review & duplicate assignments")
    void test17_employeeActionsWithExistingReviewAndDuplicateAssignmentDoNotFail() {
        StartReviewRequest revReq = new StartReviewRequest();
        revReq.setEmployeeId(emp1.getId());
        revReq.setReviewCycle("Q1-2026");
        revReq.setPeriodStart(LocalDate.now().minusDays(30));
        revReq.setPeriodEnd(LocalDate.now().plusDays(30));
        revReq.setRating(4.0);
        revReq.setManagerFeedback("Consistent delivery");
        startReviewUseCase.execute(revReq, manager.getEmail());

        TaskResponse taskDto = createSingleTask("Employee Action Stability Task", emp1, null, 8);
        Task persistedTask = taskStore.get(taskDto.getId());
        assertNotNull(persistedTask);

        // Simulate duplicate active assignment row in legacy DB before startup cleanup runs
        TaskAssignment dupAssignment = new TaskAssignment();
        dupAssignment.setTask(persistedTask);
        dupAssignment.setAssignee(emp1);
        dupAssignment.setAssignedBy(manager);
        dupAssignment.setIsPrimary(false);
        dupAssignment.setIsActive(true);
        dupAssignment.setAssignedAt(LocalDateTime.now());
        saveAssignment(dupAssignment);

        // Employee accepts task, logs daily progress, and submits final proof without IncorrectResultSizeDataAccessException
        TaskResponse accepted = statusUseCase.accept(persistedTask.getId(), emp1.getEmail());
        assertEquals(TaskStatus.IN_PROGRESS.name(), accepted.getStatus());

        TaskDailyReportResponse daily = dailyReportService.create(
                persistedTask.getId(),
                dailyReq(LocalDate.now(), 45, 3.0, "Implemented backend validation", false),
                emp1.getEmail());
        assertEquals(45, daily.getCompletionPercentage());

        SubmitProofRequest proofReq = new SubmitProofRequest();
        proofReq.setProgress(100);
        proofReq.setHoursSpent(4.0);
        proofReq.setProofLink("https://github.com/hrms/pr/777");
        proofReq.setNote("Ready for review");
        proofReq.setFinalSubmission(true);
        SubmissionResponse finalSub = submitProofUseCase.execute(persistedTask.getId(), proofReq, emp1.getEmail());
        assertEquals(TaskStatus.IN_REVIEW.name(), taskStore.get(persistedTask.getId()).getStatus().name());
        assertNotNull(finalSub.getAssignmentId());
    }

    // ─── Helpers ──────────────────────────────────────────────────────────

    private List<TaskResponse> createFiveTasksForEmployee(Employee target) {
        List<TaskResponse> list = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            list.add(createSingleTask("Sprint Task " + i, target, null, null));
        }
        return list;
    }

    private TaskResponse createSingleTask(String title, Employee assignee, Long parentId, Integer estHours) {
        TaskCreateRequest req = buildReq(title, assignee.getId(), parentId);
        req.setEstimatedHours(estHours);
        String creatorEmail = "MANAGER".equalsIgnoreCase(assignee.getRole().getName())
                ? admin.getEmail()
                : manager.getEmail();
        return createTaskUseCase.execute(req, creatorEmail);
    }

    private TaskCreateRequest buildReq(String title, Long assigneeId, Long parentId) {
        TaskCreateRequest req = new TaskCreateRequest();
        req.setTitle(title);
        req.setPriority("MEDIUM");
        req.setAssignedToId(assigneeId);
        req.setDepartmentId(engDept.getId());
        req.setBranchId(hqBranch.getId());
        req.setParentTaskId(parentId);
        req.setStartDate(LocalDateTime.now().minusDays(2));
        req.setDueDate(LocalDateTime.now().plusDays(7));
        return req;
    }

    private BulkTaskAssignRequest.TaskAssignmentMapping mapping(Long taskId, Long assigneeId) {
        BulkTaskAssignRequest.TaskAssignmentMapping m = new BulkTaskAssignRequest.TaskAssignmentMapping();
        m.setTaskId(taskId);
        m.setAssigneeIds(List.of(assigneeId));
        return m;
    }

    private TaskDailyReportRequest dailyReq(LocalDate date, int pct, double hours, String desc, Boolean draft) {
        TaskDailyReportRequest req = new TaskDailyReportRequest();
        req.setReportDate(date);
        req.setCompletionPercentage(pct);
        req.setHoursWorked(hours);
        req.setWorkDescription(desc);
        req.setPlannedWork("Plan " + desc);
        req.setCompletedWork("Completed " + desc);
        req.setSaveAsDraft(draft);
        return req;
    }

    private TaskDailyReportReviewRequest reviewReq(boolean approved, String decision, String feedback, String rating, Integer score) {
        TaskDailyReportReviewRequest req = new TaskDailyReportReviewRequest();
        req.setApproved(approved);
        req.setDecision(decision);
        req.setFeedback(feedback);
        req.setRating(rating);
        req.setRatingScore(score);
        return req;
    }

    private TaskWorkflowActionRequest actionReq(Integer progress, String comment) {
        TaskWorkflowActionRequest req = new TaskWorkflowActionRequest();
        req.setProgress(progress);
        req.setComment(comment);
        req.setReason(comment);
        return req;
    }
}
