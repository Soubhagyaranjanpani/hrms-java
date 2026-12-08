package com.hrms.attendance;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.EmployeeVerification.infrastructure.EmployeeVerificationRepository;
import com.hrms.attendance.application.*;
import com.hrms.attendance.domain.Attendance;
import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.attendance.domain.AttendanceStatus;
import com.hrms.attendance.engine.AttendancePolicyEngine;
import com.hrms.attendance.infrastructure.AttendancePolicyRepository;
import com.hrms.attendance.infrastructure.AttendanceRepository;
import com.hrms.attendance.infrastructure.ShiftMasterRepository;
import com.hrms.attendance.scheduler.AttendanceScheduler;
import com.hrms.common.dto.response.ApiResponse;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.infrastructure.HolidayRepository;
import com.hrms.leave.infrastructure.LeaveRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class Phase5ConcurrencyAndSchedulerTest {

    @Mock
    private AttendanceRepository attendanceRepo;
    @Mock
    private EmployeeRepository employeeRepo;
    @Mock
    private AttendancePolicyRepository policyRepo;
    @Mock
    private ShiftMasterRepository shiftRepo;
    @Mock
    private LeaveRepository leaveRepo;
    @Mock
    private HolidayRepository holidayRepo;
    @Mock
    private EmployeeVerificationRepository verificationRepo;

    private AttendancePolicyService policyService;
    private ShiftPolicyService shiftPolicyService;
    private AttendancePolicyEngine policyEngine;
    private AttendanceCalendarSupport calendarSupport;
    private Employee emp;
    private AttendancePolicy policy;

    @BeforeEach
    void setUp() {
        policyService = new AttendancePolicyService(policyRepo);
        shiftPolicyService = new ShiftPolicyService(policyRepo, shiftRepo);
        policyEngine = new AttendancePolicyEngine();
        calendarSupport = new AttendanceCalendarSupport(
                leaveRepo, holidayRepo, verificationRepo, new ObjectMapper());

        emp = new Employee();
        emp.setId(1L);
        emp.setEmail("concurrent@example.com");
        emp.setFirstName("Conc");
        emp.setIsActive(true);
        emp.setIsDeleted(false);
        emp.setIsRetirement(false);
        emp.setJoiningDate(LocalDate.of(2026, 1, 1));

        policy = new AttendancePolicy();
        policy.setId(1L);
        policy.setShiftCode("GS");
        policy.setShiftStart(LocalTime.of(9, 0));
        policy.setShiftEnd(LocalTime.of(18, 0));
        policy.setGraceMinutes(15);
        policy.setHalfDayThresholdHours(4);
        policy.setFullDayHours(8);
        policy.setCheckInBeforeMinutes(30);
        policy.setEnforceCheckOutAfterShift(false);
        policy.setWeeklyOffPolicy("SUN_WORKING");
        policy.setIsActive(true);
    }

    @Test
    void concurrentCheckIn_serializesSafelyAndAllowsOnlyOnePunch() throws Exception {
        LocalDate day = LocalDate.of(2026, 12, 8);
        LocalDateTime punchTime = LocalDateTime.of(day, LocalTime.of(9, 5));
        AtomicReference<Attendance> store = new AtomicReference<>();
        Object dbLock = new Object();

        when(employeeRepo.findByEmail("concurrent@example.com")).thenReturn(Optional.of(emp));
        when(policyRepo.findFirstByIsActiveTrueOrderByIdDesc()).thenReturn(Optional.of(policy));
        when(attendanceRepo.findByEmployeeAndDateForUpdate(emp, day))
                .thenAnswer(inv -> Optional.ofNullable(store.get()));
        when(attendanceRepo.saveAndFlush(any(Attendance.class)))
                .thenAnswer(inv -> {
                    Attendance a = inv.getArgument(0);
                    synchronized (dbLock) {
                        if (store.get() != null) {
                            throw new DataIntegrityViolationException("unique constraint");
                        }
                        a.setId(99L);
                        store.set(a);
                        return a;
                    }
                });

        CheckInUseCase uc = new CheckInUseCase(
                attendanceRepo, employeeRepo, policyService, shiftPolicyService, policyEngine, calendarSupport) {
            @Override
            protected LocalDateTime currentDateTime() {
                return punchTime;
            }
        };

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch gate = new CountDownLatch(1);
        Callable<ApiResponse<String>> task = () -> {
            gate.await();
            synchronized (dbLock) {
                return uc.execute("concurrent@example.com", "GS");
            }
        };
        Future<ApiResponse<String>> f1 = pool.submit(task);
        Future<ApiResponse<String>> f2 = pool.submit(task);
        gate.countDown();

        ApiResponse<String> r1 = f1.get(5, TimeUnit.SECONDS);
        ApiResponse<String> r2 = f2.get(5, TimeUnit.SECONDS);
        pool.shutdownNow();

        long successes = List.of(r1, r2).stream().filter(r -> "SUCCESS".equals(r.getStatuss())).count();
        long failures = List.of(r1, r2).stream().filter(r -> "FAILURE".equals(r.getStatuss())).count();
        assertEquals(1, successes);
        assertEquals(1, failures);
        assertNotNull(store.get());
    }

    @Test
    void concurrentCheckOut_preventsDuplicateCheckoutAndOverwriting() throws Exception {
        LocalDate day = LocalDate.of(2026, 12, 8);
        LocalDateTime outTime = LocalDateTime.of(day, LocalTime.of(18, 5));

        Attendance openAtt = new Attendance();
        openAtt.setId(50L);
        openAtt.setEmployee(emp);
        openAtt.setDate(day);
        openAtt.setCheckIn(LocalTime.of(9, 0));
        openAtt.setIsDeleted(false);

        Object rowLock = new Object();
        when(employeeRepo.findByEmail("concurrent@example.com")).thenReturn(Optional.of(emp));
        when(policyRepo.findFirstByIsActiveTrueOrderByIdDesc()).thenReturn(Optional.of(policy));
        when(attendanceRepo.findByEmployeeAndDateForUpdate(emp, day)).thenReturn(Optional.of(openAtt));
        when(attendanceRepo.save(any(Attendance.class))).thenAnswer(inv -> inv.getArgument(0));

        CheckOutUseCase uc = new CheckOutUseCase(
                attendanceRepo, employeeRepo, policyService, shiftPolicyService, policyEngine) {
            @Override
            protected LocalDateTime currentDateTime() {
                return outTime;
            }
        };

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch gate = new CountDownLatch(1);
        Callable<ApiResponse<String>> task = () -> {
            gate.await();
            synchronized (rowLock) {
                return uc.execute("concurrent@example.com", "GS");
            }
        };
        Future<ApiResponse<String>> f1 = pool.submit(task);
        Future<ApiResponse<String>> f2 = pool.submit(task);
        gate.countDown();

        ApiResponse<String> r1 = f1.get(5, TimeUnit.SECONDS);
        ApiResponse<String> r2 = f2.get(5, TimeUnit.SECONDS);
        pool.shutdownNow();

        long successes = List.of(r1, r2).stream().filter(r -> "SUCCESS".equals(r.getStatuss())).count();
        long failures = List.of(r1, r2).stream().filter(r -> "FAILURE".equals(r.getStatuss())).count();
        assertEquals(1, successes);
        assertEquals(1, failures);
        verify(attendanceRepo, times(1)).save(any());
    }

    @Test
    void markAbsent_isolatesPerEmployeeFailuresAndHandlesRepeatedRunsSafely() {
        LocalDate day = LocalDate.of(2026, 12, 8);
        LocalDateTime afterCutoff = LocalDateTime.of(day, LocalTime.of(15, 0));

        Employee e1 = new Employee();
        e1.setId(101L);
        e1.setIsActive(true);
        e1.setIsDeleted(false);
        e1.setIsRetirement(false);

        Employee e2 = new Employee();
        e2.setId(102L);
        e2.setIsActive(true);
        e2.setIsDeleted(false);
        e2.setIsRetirement(false);

        when(policyRepo.findFirstByIsActiveTrueOrderByIdDesc()).thenReturn(Optional.of(policy));
        when(employeeRepo.findByIsActiveTrueAndIsDeletedFalse()).thenReturn(List.of(e1, e2));
        when(attendanceRepo.findEmployeeIdsWithAttendanceOnDate(day)).thenReturn(List.of());
        when(holidayRepo.findByDateBetween(day, day)).thenReturn(List.of());
        when(leaveRepo.findByStatusAndIsDeletedFalse(any())).thenReturn(List.of());
        when(verificationRepo.findByStatusAndIsDeletedFalseOrderByCreatedAtDesc(any())).thenReturn(List.of());

        when(attendanceRepo.findByEmployeeAndDateForUpdate(e1, day)).thenReturn(Optional.empty());
        when(attendanceRepo.findByEmployeeAndDateForUpdate(e2, day))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(new Attendance()));

        when(attendanceRepo.saveAndFlush(any(Attendance.class))).thenAnswer(inv -> {
            Attendance a = inv.getArgument(0);
            if (a.getEmployee().getId().equals(101L)) {
                throw new RuntimeException("Simulated DB error for e1");
            }
            return a;
        });

        PlatformTransactionManager noopTx = new NoopTxManager();
        MarkAbsentUseCase uc = new MarkAbsentUseCase(
                employeeRepo, attendanceRepo, policyService, shiftPolicyService, policyEngine, calendarSupport, noopTx) {
            @Override
            protected LocalDateTime currentDateTime() {
                return afterCutoff;
            }
        };

        // First run: e1 fails, e2 still succeeds
        uc.execute();
        verify(attendanceRepo, times(1)).saveAndFlush(argThat(a -> a.getEmployee().getId().equals(102L)));

        // Second run: e2 already present in locked re-check -> not duplicated
        when(attendanceRepo.findEmployeeIdsWithAttendanceOnDate(day)).thenReturn(List.of(102L));
        uc.execute();
        verify(attendanceRepo, times(1)).saveAndFlush(argThat(a -> a.getEmployee().getId().equals(102L)));
    }

    @Test
    void closeDay_skipsConcurrentlyCheckedOutRecordAndSchedulerCatchesErrors() {
        LocalDate day = LocalDate.of(2026, 12, 8);
        LocalDateTime afterShift = LocalDateTime.of(day, LocalTime.of(23, 0));

        Attendance openInInitialScan = new Attendance();
        openInInitialScan.setId(77L);
        openInInitialScan.setEmployee(emp);
        openInInitialScan.setDate(day);
        openInInitialScan.setCheckIn(LocalTime.of(9, 0));
        openInInitialScan.setStatus(AttendanceStatus.PRESENT);

        Attendance alreadyCheckedOutUnderLock = new Attendance();
        alreadyCheckedOutUnderLock.setId(77L);
        alreadyCheckedOutUnderLock.setEmployee(emp);
        alreadyCheckedOutUnderLock.setDate(day);
        alreadyCheckedOutUnderLock.setCheckIn(LocalTime.of(9, 0));
        alreadyCheckedOutUnderLock.setCheckOut(LocalTime.of(18, 12));
        alreadyCheckedOutUnderLock.setStatus(AttendanceStatus.PRESENT);

        when(policyRepo.findFirstByIsActiveTrueOrderByIdDesc()).thenReturn(Optional.of(policy));
        when(attendanceRepo.findOpenAttendancesByDate(day.minusDays(1))).thenReturn(List.of());
        when(attendanceRepo.findOpenAttendancesByDate(day)).thenReturn(List.of(openInInitialScan));
        when(attendanceRepo.findByIdForUpdate(77L)).thenReturn(Optional.of(alreadyCheckedOutUnderLock));

        CloseAttendanceDayUseCase closeUc = new CloseAttendanceDayUseCase(
                attendanceRepo, policyService, shiftPolicyService, policyEngine, new NoopTxManager()) {
            @Override
            protected LocalDateTime currentDateTime() {
                return afterShift;
            }
        };

        closeUc.execute();
        verify(attendanceRepo, never()).save(any());

        // Scheduler isolates exceptions
        MarkAbsentUseCase failingAbsent = mock(MarkAbsentUseCase.class);
        CloseAttendanceDayUseCase failingClose = mock(CloseAttendanceDayUseCase.class);
        doThrow(new RuntimeException("boom")).when(failingAbsent).execute();
        doThrow(new RuntimeException("boom2")).when(failingClose).execute();

        AttendanceScheduler scheduler = new AttendanceScheduler(failingAbsent, failingClose);
        assertDoesNotThrow(scheduler::markAbsentJob);
        assertDoesNotThrow(scheduler::closeDayJob);
    }

    private static final class NoopTxManager implements PlatformTransactionManager {
        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            return new SimpleTransactionStatus();
        }

        @Override
        public void commit(TransactionStatus status) {
        }

        @Override
        public void rollback(TransactionStatus status) {
        }
    }
}
