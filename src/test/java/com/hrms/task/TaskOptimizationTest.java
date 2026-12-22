package com.hrms.task;

import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.infrastructure.LeaveRepository;
import com.hrms.master.domain.Role;
import com.hrms.master.infrastructure.BranchRepository;
import com.hrms.master.infrastructure.DepartmentRepository;
import com.hrms.task.application.*;
import com.hrms.task.domain.*;
import com.hrms.task.dto.EmployeeProgressResponse;
import com.hrms.task.dto.TaskDashboardOverviewResponse;
import com.hrms.task.dto.TaskResponse;
import com.hrms.task.infrastructure.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TaskOptimizationTest {

    @Mock private TaskRepository taskRepo;
    @Mock private EmployeeRepository employeeRepo;
    @Mock private DepartmentRepository departmentRepo;
    @Mock private BranchRepository branchRepo;
    @Mock private LeaveRepository leaveRepo;
    @Mock private TaskAssignmentRepository assignmentRepo;
    @Mock private TaskCommentRepository commentRepo;
    @Mock private TaskEscalationRepository escalationRepo;
    @Mock private TaskActivityLogRepository activityRepo;
    @Mock private TaskNotificationRepository notificationRepo;
    @Mock private TaskSubmissionRepository submissionRepo;

    @Test
    void mapToResponseBatch_usesSingleBatchLeaveQueryInsteadOfPerTaskNPlusOne() {
        AccessScopeService scope = new AccessScopeService(employeeRepo);
        TaskLeaveOverlapValidator overlapValidator = new TaskLeaveOverlapValidator(leaveRepo);
        CreateTaskUseCase useCase = new CreateTaskUseCase(
                taskRepo, employeeRepo, departmentRepo, branchRepo, scope, overlapValidator,
                assignmentRepo, null, null, null, commentRepo);

        Employee e1 = emp(10L, "e1@test.com", "EMPLOYEE");
        Employee e2 = emp(11L, "e2@test.com", "EMPLOYEE");
        LocalDateTime now = LocalDateTime.now();

        Task t1 = task(1L, e1, now, now.plusDays(2));
        Task t2 = task(2L, e2, now, now.plusDays(3));

        when(taskRepo.countSubtasksByParentIds(List.of(1L, 2L)))
                .thenReturn(List.<Object[]>of(new Object[]{1L, 3L, 1L}));
        when(commentRepo.countActiveByTaskIds(List.of(1L, 2L))).thenReturn(List.of());
        when(assignmentRepo.findByTask_IdInAndIsActiveTrue(List.of(1L, 2L))).thenReturn(List.of());
        when(leaveRepo.findApprovedOverlappingLeavesForEmployees(
                eq(Set.of(10L, 11L)), eq(LeaveStatus.APPROVED), any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(List.of());

        List<TaskResponse> responses = useCase.mapToResponseBatch(List.of(t1, t2));

        assertEquals(2, responses.size());
        assertEquals(3, responses.get(0).getSubtaskCount());
        assertEquals(1, responses.get(0).getCompletedSubtaskCount());
        verify(leaveRepo, times(1)).findApprovedOverlappingLeavesForEmployees(anySet(), any(), any(), any());
        verify(leaveRepo, never()).findByEmployeeAndStartDateLessThanEqualAndEndDateGreaterThanEqual(any(), any(), any());
    }

    @Test
    void escalationJob_checksPendingInOneQueryAndSavesInBatch() {
        TaskEscalationJob job = new TaskEscalationJob(taskRepo, escalationRepo);
        Employee mgr = emp(1L, "m@test.com", "MANAGER");
        Task t1 = task(1L, mgr, LocalDateTime.now().minusDays(3), LocalDateTime.now().minusDays(1));
        Task t2 = task(2L, mgr, LocalDateTime.now().minusDays(3), LocalDateTime.now().minusDays(1));

        when(taskRepo.findOverdueTasks()).thenReturn(List.of(t1, t2));
        when(escalationRepo.findTaskIdsByStatus("PENDING")).thenReturn(Set.of(1L));

        job.run();

        verify(escalationRepo, never()).findByTask(any());
        verify(escalationRepo, times(1)).saveAll(argThat(list -> {
            int size = 0;
            for (TaskEscalation e : list) {
                size++;
                assertEquals(2L, e.getTask().getId());
            }
            return size == 1;
        }));
    }

    @Test
    void dashboardOverview_returnsConsolidatedSummaryAndReportCounts() {
        AccessScopeService scope = new AccessScopeService(employeeRepo);
        CreateTaskUseCase createTaskUseCase = new CreateTaskUseCase(
                taskRepo, employeeRepo, departmentRepo, branchRepo, scope, null,
                assignmentRepo, null, null, null, commentRepo);
        TaskDashboardService service = new TaskDashboardService(
                taskRepo, scope, createTaskUseCase, assignmentRepo, activityRepo, notificationRepo, submissionRepo);

        Employee admin = emp(1L, "admin@test.com", "ADMIN");
        Task t1 = task(1L, admin, LocalDateTime.now().minusDays(1), LocalDateTime.now().plusDays(2));
        t1.setStatus(TaskStatus.IN_PROGRESS);
        Task t2 = task(2L, admin, LocalDateTime.now().minusDays(1), LocalDateTime.now().plusDays(2));
        t2.setStatus(TaskStatus.COMPLETED);

        when(employeeRepo.findByEmail("admin@test.com")).thenReturn(Optional.of(admin));
        when(taskRepo.findAllActiveWithAssociations()).thenReturn(List.of(t1, t2));
        when(notificationRepo.countByRecipientIdAndIsReadFalse(1L)).thenReturn(2L);
        when(submissionRepo.countReportMetricsByTaskIds(List.of(1L, 2L))).thenReturn(new Object[]{5L, 2L});
        when(activityRepo.findAllByOrderByCreatedAtDescIdDesc(any())).thenReturn(List.of());
        when(taskRepo.countSubtasksByParentIds(anyList())).thenReturn(List.of());
        when(commentRepo.countActiveByTaskIds(anyList())).thenReturn(List.of());
        when(assignmentRepo.findByTask_IdInAndIsActiveTrue(anyList())).thenReturn(List.of());

        TaskDashboardOverviewResponse overview = service.getOverview("admin@test.com", null, null, null, false, 15, 14);

        assertNotNull(overview.getSummary());
        assertEquals(2L, overview.getSummary().getTotalTasks());
        assertEquals(1L, overview.getSummary().getCompletedTasks());
        assertEquals(50, overview.getSummary().getCompletionPercentage());
        assertEquals(5L, overview.getSummary().getDailyReports());
        assertEquals(2L, overview.getSummary().getPendingDailyReports());
    }

    @Test
    void teamProgress_usesSingleBatchTaskStatsQueryInsteadOfPerEmployeeNPlusOne() {
        AccessScopeService scope = new AccessScopeService(employeeRepo);
        GetEmployeeTaskStatsUseCase statsUseCase = mock(GetEmployeeTaskStatsUseCase.class);
        GetEmployeeProgressUseCase empProgress = new GetEmployeeProgressUseCase(scope, employeeRepo, submissionRepo, statsUseCase);
        GetTeamProgressUseCase teamProgress = new GetTeamProgressUseCase(scope, submissionRepo, empProgress, taskRepo);

        Employee admin = emp(1L, "admin@test.com", "ADMIN");
        Employee e1 = emp(10L, "e1@test.com", "EMPLOYEE");
        Employee e2 = emp(11L, "e2@test.com", "EMPLOYEE");

        when(employeeRepo.findByEmail("admin@test.com")).thenReturn(Optional.of(admin));
        when(employeeRepo.findByIsActiveTrueAndIsDeletedFalse()).thenReturn(List.of(e1, e2));
        when(submissionRepo.findActiveBySubmittedByIdInAndSubmissionDateBetween(
                eq(List.of(10L, 11L)), any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(List.of());
        when(taskRepo.aggregateTaskStatsByEmployeeIds(List.of(10L, 11L)))
                .thenReturn(List.<Object[]>of(new Object[]{10L, 5L, 1L, 2L, 2L, 0L}));

        List<EmployeeProgressResponse> result = teamProgress.execute("admin@test.com", null, null, null);

        assertEquals(2, result.size());
        assertEquals(5L, result.get(0).getTaskStats().getTotalAssigned());
        assertEquals(0L, result.get(1).getTaskStats().getTotalAssigned());
        verify(taskRepo, times(1)).aggregateTaskStatsByEmployeeIds(List.of(10L, 11L));
        verify(statsUseCase, never()).execute(anyLong());
    }

    private Employee emp(Long id, String email, String roleName) {
        Employee e = new Employee();
        e.setId(id);
        e.setEmail(email);
        e.setFirstName("User");
        e.setLastName(String.valueOf(id));
        Role r = new Role();
        r.setName(roleName);
        e.setRole(r);
        return e;
    }

    private Task task(Long id, Employee assignee, LocalDateTime start, LocalDateTime due) {
        Task t = new Task();
        t.setId(id);
        t.setTaskCode("TSK-000" + id);
        t.setTitle("Task " + id);
        t.setAssignedTo(assignee);
        t.setAssignedBy(assignee);
        t.setStatus(TaskStatus.IN_PROGRESS);
        t.setStartDate(start);
        t.setDueDate(due);
        t.setIsDeleted(false);
        return t;
    }
}
