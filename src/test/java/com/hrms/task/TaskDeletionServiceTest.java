package com.hrms.task;

import com.hrms.employee.domain.Employee;
import com.hrms.master.domain.Role;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.task.application.*;
import com.hrms.task.domain.*;
import com.hrms.task.dto.BulkDeleteResultResponse;
import com.hrms.task.infrastructure.TaskActivityLogRepository;
import com.hrms.task.infrastructure.TaskRepository;
import com.hrms.task.infrastructure.TaskSubmissionRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TaskDeletionServiceTest {

    @Mock private TaskRepository taskRepo;
    @Mock private TaskSubmissionRepository submissionRepo;
    @Mock private EmployeeRepository employeeRepo;
    @Mock private TaskActivityService activityService;
    @Mock private TaskNotificationService notificationService;
    @Mock private TaskAssignmentSyncService assignmentSync;
    @Mock private CreateTaskUseCase createTaskUseCase;
    @Mock private FileStorageService fileStorageService;
    @Mock private EntityManager entityManager;

    private AccessScopeService scope;
    private TaskDailyReportService reportService;
    private DeleteTaskUseCase deleteTaskUseCase;

    private Employee admin;
    private Employee hr;
    private Employee manager;
    private Employee employee1;
    private Employee employee2;

    @BeforeEach
    void setUp() {
        scope = new AccessScopeService(employeeRepo);
        reportService = new TaskDailyReportService(
                taskRepo,
                submissionRepo,
                scope,
                activityService,
                notificationService,
                assignmentSync,
                createTaskUseCase,
                fileStorageService,
                entityManager
        );
        deleteTaskUseCase = new DeleteTaskUseCase(
                taskRepo,
                scope,
                createTaskUseCase,
                assignmentSync,
                activityService,
                submissionRepo,
                fileStorageService,
                entityManager,
                null
        );

        admin = emp(1L, "admin@test.com", "Admin", "ADMIN", null);
        hr = emp(2L, "hr@test.com", "HR", "HR", null);
        manager = emp(3L, "mgr@test.com", "Manager", "MANAGER", null);
        employee1 = emp(4L, "emp1@test.com", "Emp One", "EMPLOYEE", manager);
        employee2 = emp(5L, "emp2@test.com", "Emp Two", "EMPLOYEE", null);
    }

    @Test
    void deleteReport_physicallyDeletesAndRecalculatesTaskHoursAndProgress() {
        Task task = task(10L, manager, employee1, TaskStatus.IN_PROGRESS, 80, 10);
        TaskSubmission r1 = report(101L, task, employee1, SubmissionStatus.APPROVED, 80, 6.0);
        TaskSubmission r2 = report(102L, task, employee1, SubmissionStatus.APPROVED, 40, 4.0);

        when(employeeRepo.findByEmail("admin@test.com")).thenReturn(Optional.of(admin));
        when(submissionRepo.findAllWithTaskByIdIn(List.of(101L))).thenReturn(List.of(r1));
        when(submissionRepo.deleteByIdInPhysical(List.of(101L))).thenReturn(1);
        when(taskRepo.findById(10L)).thenReturn(Optional.of(task));
        when(submissionRepo.findByTaskOrderBySubmittedAtDesc(task)).thenReturn(List.of(r2));
        when(taskRepo.save(any(Task.class))).thenAnswer(inv -> inv.getArgument(0));

        BulkDeleteResultResponse res = reportService.deleteReport(101L, "admin@test.com");

        assertTrue(res.isSuccess());
        assertEquals(1, res.getDeletedCount());
        assertEquals(List.of(101L), res.getDeletedIds());
        assertEquals(4, task.getActualHours());
        assertEquals(40, task.getApprovedProgress());
        assertEquals(40, task.getProgress());
        assertEquals(40, task.getReportedProgress());
        verify(submissionRepo).clearParentSubmissionRefs(List.of(101L));
        verify(submissionRepo).deleteByIdInPhysical(List.of(101L));
        verify(taskRepo, never()).delete(any(Task.class));
    }

    @Test
    void bulkDeleteReports_throwsNotFoundAndDoesNotDeleteWhenAnyIdMissing() {
        Task task = task(10L, manager, employee1, TaskStatus.IN_PROGRESS, 40, 4);
        TaskSubmission r1 = report(101L, task, employee1, SubmissionStatus.SUBMITTED, 40, 4.0);

        when(employeeRepo.findByEmail("admin@test.com")).thenReturn(Optional.of(admin));
        when(submissionRepo.findAllWithTaskByIdIn(List.of(101L, 999L))).thenReturn(List.of(r1));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> reportService.bulkDeleteReports(List.of(101L, 999L), "admin@test.com"));

        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
        verify(submissionRepo, never()).deleteByIdInPhysical(any());
    }

    @Test
    void deleteAllAuthorized_blocksHrReadOnlyWithForbidden() {
        when(employeeRepo.findByEmail("hr@test.com")).thenReturn(Optional.of(hr));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> reportService.deleteAllAuthorized(null, null, null, null, false, "hr@test.com"));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        verify(submissionRepo, never()).deleteByIdInPhysical(any());
    }

    @Test
    void deleteAllAuthorized_employeeDeletesOnlyOwnUnapprovedDailyReports() {
        Task t1 = task(10L, manager, employee1, TaskStatus.IN_PROGRESS, 60, 6);
        TaskSubmission ownSubmitted = report(101L, t1, employee1, SubmissionStatus.SUBMITTED, 40, 3.0);
        TaskSubmission ownApproved = report(102L, t1, employee1, SubmissionStatus.APPROVED, 60, 3.0);
        TaskSubmission otherSubmitted = report(103L, t1, employee2, SubmissionStatus.SUBMITTED, 20, 2.0);

        when(employeeRepo.findByEmail("emp1@test.com")).thenReturn(Optional.of(employee1));
        when(submissionRepo.findAllActiveSubmissionsWithDetails()).thenReturn(List.of(ownSubmitted, ownApproved, otherSubmitted));
        when(submissionRepo.findAllWithTaskByIdIn(List.of(101L))).thenReturn(List.of(ownSubmitted));
        when(submissionRepo.deleteByIdInPhysical(List.of(101L))).thenReturn(1);
        when(taskRepo.findById(10L)).thenReturn(Optional.of(t1));
        when(submissionRepo.findByTaskOrderBySubmittedAtDesc(t1)).thenReturn(List.of(ownApproved, otherSubmitted));
        when(taskRepo.save(any(Task.class))).thenAnswer(inv -> inv.getArgument(0));

        BulkDeleteResultResponse res = reportService.deleteAllAuthorized(
                null, null, null, null, false, "emp1@test.com");

        assertEquals(1, res.getDeletedCount());
        assertEquals(List.of(101L), res.getDeletedIds());
        verify(submissionRepo).deleteByIdInPhysical(List.of(101L));
    }

    @Test
    void emptyTrash_restrictedToAdmin() {
        when(employeeRepo.findByEmail("mgr@test.com")).thenReturn(Optional.of(manager));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> deleteTaskUseCase.emptyTrash("mgr@test.com"));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void executePermanent_throwsForbiddenForUnauthorizedManager() {
        Task otherTask = task(50L, admin, employee2, TaskStatus.PENDING_APPROVAL, 0, 0);
        when(employeeRepo.findByEmail("mgr@test.com")).thenReturn(Optional.of(manager));
        when(taskRepo.findById(50L)).thenReturn(Optional.of(otherTask));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> deleteTaskUseCase.executePermanent(50L, "mgr@test.com"));

        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void deleteReport_cleansMatchingLegacyDailyReportRowsWhenLegacyTablesExist() {
        Task task = task(10L, manager, employee1, TaskStatus.IN_PROGRESS, 40, 4);
        TaskSubmission r1 = report(101L, task, employee1, SubmissionStatus.SUBMITTED, 40, 4.0);

        when(employeeRepo.findByEmail("admin@test.com")).thenReturn(Optional.of(admin));
        when(submissionRepo.findAllWithTaskByIdIn(List.of(101L))).thenReturn(List.of(r1));
        when(submissionRepo.deleteByIdInPhysical(List.of(101L))).thenReturn(1);
        when(taskRepo.findById(10L)).thenReturn(Optional.of(task));
        when(submissionRepo.findByTaskOrderBySubmittedAtDesc(task)).thenReturn(List.of());
        when(taskRepo.save(any(Task.class))).thenAnswer(inv -> inv.getArgument(0));

        Query probeQuery = mock(Query.class);
        Query deleteReviewsQuery = mock(Query.class);
        Query deleteReportsQuery = mock(Query.class);
        when(entityManager.createNativeQuery(contains("information_schema.tables"))).thenReturn(probeQuery);
        when(probeQuery.getResultList()).thenReturn(List.of("task_daily_reports", "task_daily_reviews"));
        when(entityManager.createNativeQuery(startsWith("DELETE FROM task_daily_reviews"))).thenReturn(deleteReviewsQuery);
        when(entityManager.createNativeQuery(startsWith("DELETE FROM task_daily_reports"))).thenReturn(deleteReportsQuery);
        when(deleteReviewsQuery.setParameter(anyString(), any())).thenReturn(deleteReviewsQuery);
        when(deleteReportsQuery.setParameter(anyString(), any())).thenReturn(deleteReportsQuery);

        BulkDeleteResultResponse res = reportService.deleteReport(101L, "admin@test.com");

        assertTrue(res.isSuccess());
        assertEquals(1, res.getDeletedCount());
        verify(deleteReviewsQuery).executeUpdate();
        verify(deleteReportsQuery).executeUpdate();
    }

    @Test
    void executePermanent_skipsMissingOptionalTablesInsteadOfRollingBack() {
        Task t = task(10L, manager, employee1, TaskStatus.IN_PROGRESS, 20, 2);
        when(employeeRepo.findByEmail("admin@test.com")).thenReturn(Optional.of(admin));
        when(taskRepo.findById(10L)).thenReturn(Optional.of(t));
        when(taskRepo.findByParentTask_Id(10L)).thenReturn(List.of());

        Query probeQuery = mock(Query.class);
        Query deleteTaskQuery = mock(Query.class);
        when(entityManager.createNativeQuery(contains("information_schema.tables"))).thenReturn(probeQuery);
        when(probeQuery.getResultList()).thenReturn(List.of("tasks"));
        when(entityManager.createNativeQuery("DELETE FROM tasks WHERE id = :id")).thenReturn(deleteTaskQuery);
        when(deleteTaskQuery.setParameter("id", 10L)).thenReturn(deleteTaskQuery);
        when(deleteTaskQuery.executeUpdate()).thenReturn(1);

        BulkDeleteResultResponse res = deleteTaskUseCase.executePermanent(10L, "admin@test.com");

        assertTrue(res.isSuccess());
        assertEquals(1, res.getDeletedCount());
        verify(entityManager, never()).createNativeQuery(contains("task_daily_reports"));
        verify(entityManager, never()).createNativeQuery(contains("task_outbox_events"));
    }

    @Test
    void activityService_truncatesOverlongDescriptionToSafe255Chars() {
        TaskActivityLogRepository activityRepo = mock(TaskActivityLogRepository.class);
        TaskActivityService service = new TaskActivityService(activityRepo);
        Task task = task(10L, manager, employee1, TaskStatus.IN_PROGRESS, 0, 0);
        String longDesc = "A".repeat(400);

        service.log(task, admin, "REPORT_DELETED", "dailyReport", "1", "0", longDesc);

        ArgumentCaptor<TaskActivityLog> captor = ArgumentCaptor.forClass(TaskActivityLog.class);
        verify(activityRepo).save(captor.capture());
        assertNotNull(captor.getValue().getDescription());
        assertTrue(captor.getValue().getDescription().length() <= 255);
    }

    private Employee emp(Long id, String email, String name, String roleName, Employee mgr) {
        Employee e = new Employee();
        e.setId(id);
        e.setEmail(email);
        e.setFirstName(name);
        e.setLastName("User");
        Role r = new Role();
        r.setName(roleName);
        e.setRole(r);
        e.setManager(mgr);
        return e;
    }

    private Task task(Long id, Employee by, Employee to, TaskStatus st, int progress, int actualHours) {
        Task t = new Task();
        t.setId(id);
        t.setTaskCode("TSK-00" + id);
        t.setTitle("Task " + id);
        t.setAssignedBy(by);
        t.setAssignedTo(to);
        t.setStatus(st);
        t.setProgress(progress);
        t.setActualHours(actualHours);
        t.setIsDeleted(false);
        return t;
    }

    private TaskSubmission report(Long id, Task task, Employee by, SubmissionStatus status, int progress, double hours) {
        TaskSubmission s = new TaskSubmission();
        s.setId(id);
        s.setTask(task);
        s.setSubmittedBy(by);
        s.setFinalSubmission(false);
        s.setIsDraft(false);
        s.setStatus(status);
        s.setProgressPercent(progress);
        s.setHoursSpent(hours);
        s.setWorkDate(LocalDate.now());
        s.setSubmissionDate(LocalDate.now());
        return s;
    }
}
