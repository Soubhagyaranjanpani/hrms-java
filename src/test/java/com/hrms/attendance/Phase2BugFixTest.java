package com.hrms.attendance;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.EmployeeVerification.infrastructure.EmployeeVerificationRepository;
import com.hrms.attendance.application.*;
import com.hrms.attendance.domain.Attendance;
import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.attendance.domain.AttendanceStatus;
import com.hrms.attendance.dto.AttendanceLeaveDashboardResponse;
import com.hrms.attendance.dto.AttendanceResponse;
import com.hrms.attendance.dto.AttendanceSummaryResponse;
import com.hrms.attendance.engine.AttendancePolicyEngine;
import com.hrms.attendance.infrastructure.AttendancePolicyRepository;
import com.hrms.attendance.infrastructure.AttendanceRepository;
import com.hrms.common.dto.response.ApiResponse;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.Holiday;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.LeaveType;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.infrastructure.HolidayRepository;
import com.hrms.leave.infrastructure.LeaveRepository;
import com.hrms.master.domain.Branch;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class Phase2BugFixTest {

    @Mock
    private AttendanceRepository attendanceRepo;
    @Mock
    private EmployeeRepository employeeRepo;
    @Mock
    private AttendancePolicyRepository policyRepo;
    @Mock
    private AttendancePolicyService policyService;
    @Mock
    private ShiftPolicyService shiftPolicyService;
    @Mock
    private LeaveRepository leaveRepo;
    @Mock
    private HolidayRepository holidayRepo;
    @Mock
    private EmployeeVerificationRepository verificationRepo;

    private AttendancePolicyEngine policyEngine;
    private AttendanceCalendarSupport calendarSupport;
    private Employee activeEmployee;
    private AttendancePolicy defaultPolicy;

    @BeforeEach
    void setUp() {
        policyEngine = new AttendancePolicyEngine();
        calendarSupport = new AttendanceCalendarSupport(
                leaveRepo, holidayRepo, verificationRepo, new ObjectMapper());

        activeEmployee = new Employee();
        activeEmployee.setId(1L);
        activeEmployee.setEmail("emp@example.com");
        activeEmployee.setFirstName("Arup");
        activeEmployee.setIsActive(true);
        activeEmployee.setIsDeleted(false);
        activeEmployee.setIsRetirement(false);
        activeEmployee.setJoiningDate(LocalDate.now().minusMonths(6));

        defaultPolicy = new AttendancePolicy();
        defaultPolicy.setId(10L);
        defaultPolicy.setName("Default");
        defaultPolicy.setShiftStart(LocalTime.of(9, 0));
        defaultPolicy.setShiftEnd(LocalTime.of(18, 0));
        defaultPolicy.setGraceMinutes(15);
        defaultPolicy.setHalfDayThresholdHours(4);
        defaultPolicy.setFullDayHours(8);
        defaultPolicy.setBreakMinutes(60);
        defaultPolicy.setAllowOvertime(true);
        defaultPolicy.setIsActive(true);
    }

    @Test
    void policyService_getActive_doesNotMutateAndThrowsNotFoundWhenEmpty() {
        when(policyRepo.findFirstByIsActiveTrueOrderByIdDesc()).thenReturn(Optional.empty());
        when(policyRepo.findByIsActiveTrue()).thenReturn(List.of());

        AttendancePolicyService service = new AttendancePolicyService(policyRepo);
        assertThrows(NoSuchElementException.class, service::getActive);
        verify(policyRepo, never()).save(any());
    }

    @Test
    void policyService_save_rejectsHalfDayExceedingFullDay() {
        AttendancePolicy invalid = new AttendancePolicy();
        invalid.setName("Invalid Policy");
        invalid.setShiftStart(LocalTime.of(9, 0));
        invalid.setShiftEnd(LocalTime.of(18, 0));
        invalid.setHalfDayThresholdHours(9);
        invalid.setFullDayHours(8);

        AttendancePolicyService service = new AttendancePolicyService(policyRepo);
        assertThrows(IllegalArgumentException.class, () -> service.save(invalid));

        AttendancePolicy zeroHalf = new AttendancePolicy();
        zeroHalf.setName("Zero Half");
        zeroHalf.setShiftStart(LocalTime.of(9, 0));
        zeroHalf.setShiftEnd(LocalTime.of(18, 0));
        zeroHalf.setHalfDayThresholdHours(0);
        zeroHalf.setFullDayHours(8);
        assertThrows(IllegalArgumentException.class, () -> service.save(zeroHalf));

        AttendancePolicy blankName = new AttendancePolicy();
        blankName.setName("   ");
        blankName.setShiftStart(LocalTime.of(9, 0));
        blankName.setShiftEnd(LocalTime.of(18, 0));
        assertThrows(IllegalArgumentException.class, () -> service.save(blankName));
    }

    @Test
    void policyEngine_preventsNegativeHoursAndCalculatesOvertime() {
        Attendance att = new Attendance();
        att.setCheckIn(LocalTime.of(18, 0));
        att.setCheckOut(LocalTime.of(9, 0));
        defaultPolicy.setIsNightShift(false);

        policyEngine.applyPolicy(att, defaultPolicy);
        assertTrue(att.getWorkingHours() >= 0.0);
        assertEquals(0.0, att.getWorkingHours());
        assertEquals(AttendanceStatus.ABSENT, att.getStatus());

        Attendance full = new Attendance();
        full.setCheckIn(LocalTime.of(9, 0));
        full.setCheckOut(LocalTime.of(20, 0));
        policyEngine.applyPolicy(full, defaultPolicy);
        assertEquals(11.0, full.getWorkingHours());
        assertEquals(3.0, full.getOvertimeHours());
        assertEquals(AttendanceStatus.PRESENT, full.getStatus());
    }

    @Test
    void checkIn_rejectsInactiveEmployeeAndDuplicateCheckIn() {
        CheckInUseCase useCase = new CheckInUseCase(
                attendanceRepo, employeeRepo, policyService, shiftPolicyService, policyEngine, calendarSupport);

        activeEmployee.setIsActive(false);
        when(employeeRepo.findByEmail("emp@example.com")).thenReturn(Optional.of(activeEmployee));

        ApiResponse<String> inactiveRes = useCase.execute("emp@example.com", "GS");
        assertEquals("FAILURE", inactiveRes.getStatuss());
        assertTrue(inactiveRes.getMessage().contains("inactive"));

        activeEmployee.setIsActive(true);
        Attendance existing = new Attendance();
        existing.setCheckIn(LocalTime.of(9, 5));
        defaultPolicy.setCheckInBeforeMinutes(1440);
        defaultPolicy.setWeeklyOffPolicy("SUN_WORKING");
        ShiftPolicyService.ResolvedShift gs = new ShiftPolicyService.ResolvedShift(
                "GS", "General Shift", LocalTime.of(0, 0), LocalTime.of(23, 59), 24.0, 0, 15, false);
        when(policyService.findActiveOptional()).thenReturn(Optional.of(defaultPolicy));
        when(shiftPolicyService.resolveEffectiveShift("GS", defaultPolicy)).thenReturn(gs);
        when(attendanceRepo.findByEmployeeAndDateForUpdate(activeEmployee, LocalDate.now()))
                .thenReturn(Optional.of(existing));

        ApiResponse<String> dupRes = useCase.execute("emp@example.com", "GS");
        assertEquals("FAILURE", dupRes.getStatuss());
        assertEquals("Already checked in today", dupRes.getMessage());
    }

    @Test
    void checkOut_supportsShiftCodeSignatureAndOvernightOpenShift() {
        CheckOutUseCase useCase = new CheckOutUseCase(
                attendanceRepo, employeeRepo, policyService, shiftPolicyService, policyEngine);

        Attendance yesterdayOpen = new Attendance();
        yesterdayOpen.setId(55L);
        yesterdayOpen.setEmployee(activeEmployee);
        yesterdayOpen.setDate(LocalDate.now().minusDays(1));
        yesterdayOpen.setCheckIn(LocalTime.of(22, 0));

        defaultPolicy.setShiftStart(LocalTime.of(22, 0));
        defaultPolicy.setShiftEnd(LocalTime.of(6, 0));
        defaultPolicy.setIsNightShift(true);
        defaultPolicy.setEnforceCheckOutAfterShift(false);
        ShiftPolicyService.ResolvedShift ns = new ShiftPolicyService.ResolvedShift(
                "NS", "Night Shift", LocalTime.of(22, 0), LocalTime.of(6, 0), 8.0, 45, 15, true);

        when(employeeRepo.findByEmail("emp@example.com")).thenReturn(Optional.of(activeEmployee));
        when(attendanceRepo.findByEmployeeAndDateForUpdate(activeEmployee, LocalDate.now()))
                .thenReturn(Optional.empty());
        when(attendanceRepo.findByEmployeeAndDateForUpdate(activeEmployee, LocalDate.now().minusDays(1)))
                .thenReturn(Optional.of(yesterdayOpen));
        when(policyService.findActiveOptional()).thenReturn(Optional.of(defaultPolicy));
        when(shiftPolicyService.resolveEffectiveShift("NS", defaultPolicy)).thenReturn(ns);

        ApiResponse<String> res = useCase.execute("emp@example.com", "NS");
        assertEquals("SUCCESS", res.getStatuss());
        assertNotNull(yesterdayOpen.getCheckOut());
        verify(attendanceRepo).save(yesterdayOpen);
    }

    @Test
    void getMyAttendance_filtersDeletedAndHandlesNullStatus() {
        GetMyAttendanceUseCase useCase = new GetMyAttendanceUseCase(attendanceRepo, employeeRepo);
        Attendance att = new Attendance();
        att.setId(1L);
        att.setDate(LocalDate.now());
        att.setStatus(null);
        att.setEmployee(activeEmployee);

        when(employeeRepo.findByEmail("emp@example.com")).thenReturn(Optional.of(activeEmployee));
        when(attendanceRepo.findByEmployeeAndIsDeletedFalseOrderByDateDesc(activeEmployee))
                .thenReturn(List.of(att));

        List<AttendanceResponse> list = useCase.execute("emp@example.com");
        assertEquals(1, list.size());
        assertEquals("ABSENT", list.get(0).getStatus());
        assertEquals("Arup", list.get(0).getEmployeeName());
    }

    @Test
    void summary_countsOnlyApprovedNonDeletedLeavesWithoutDoubleCounting() {
        GetAttendanceSummaryUseCase useCase = new GetAttendanceSummaryUseCase(
                attendanceRepo, empRepoOrFallback(), policyService, calendarSupport);
        LocalDate start = LocalDate.of(2026, 12, 1);

        Attendance leaveAtt = new Attendance();
        leaveAtt.setDate(start.plusDays(1));
        leaveAtt.setStatus(AttendanceStatus.LEAVE);

        Leave approved = new Leave();
        approved.setStatus(LeaveStatus.APPROVED);
        approved.setIsDeleted(false);
        approved.setStartDate(start.plusDays(1)); // Dec 2 (Wed)
        approved.setEndDate(start.plusDays(2));   // Dec 3 (Thu)

        Leave pending = new Leave();
        pending.setStatus(LeaveStatus.PENDING);
        pending.setIsDeleted(false);
        pending.setStartDate(start.plusDays(3));
        pending.setEndDate(start.plusDays(4));

        when(employeeRepo.findByEmail("emp@example.com")).thenReturn(Optional.of(activeEmployee));
        when(policyService.findActiveOptional()).thenReturn(Optional.of(defaultPolicy));
        when(attendanceRepo.findByEmployeeAndDateBetweenAndIsDeletedFalse(any(), any(), any()))
                .thenReturn(List.of(leaveAtt));
        when(leaveRepo.findByEmployeeAndStartDateLessThanEqualAndEndDateGreaterThanEqual(any(), any(), any()))
                .thenReturn(List.of(approved, pending));

        AttendanceSummaryResponse res = useCase.execute("emp@example.com", 12, 2026);
        assertEquals(2, res.getLeaveDays());
    }

    private EmployeeRepository empRepoOrFallback() {
        return employeeRepo;
    }

    @Test
    void dashboard_ignoresPendingLeavesOtherBranchHolidaysAndFutureDates() {
        GetAttendanceLeaveDashboardUseCase useCase = new GetAttendanceLeaveDashboardUseCase(
                attendanceRepo, employeeRepo, policyService, calendarSupport);

        Branch empBranch = new Branch();
        empBranch.setId(1L);
        Branch otherBranch = new Branch();
        otherBranch.setId(2L);
        activeEmployee.setBranch(empBranch);

        LocalDate today = LocalDate.now();
        LocalDate targetDay = today.withDayOfMonth(Math.min(28, today.lengthOfMonth()));

        Leave pending = new Leave();
        pending.setStatus(LeaveStatus.PENDING);
        pending.setIsDeleted(false);
        pending.setStartDate(targetDay);
        pending.setEndDate(targetDay);
        LeaveType lt = new LeaveType();
        lt.setName("Sick");
        pending.setLeaveType(lt);

        Holiday otherBranchHoliday = new Holiday();
        otherBranchHoliday.setDate(targetDay);
        otherBranchHoliday.setBranch(otherBranch);
        otherBranchHoliday.setIsActive(true);
        otherBranchHoliday.setIsDeleted(false);

        when(employeeRepo.findByEmail("emp@example.com")).thenReturn(Optional.of(activeEmployee));
        when(attendanceRepo.findByEmployeeAndDateBetweenAndIsDeletedFalse(any(), any(), any())).thenReturn(List.of());
        when(leaveRepo.findByEmployeeAndStartDateLessThanEqualAndEndDateGreaterThanEqual(any(), any(), any()))
                .thenReturn(List.of(pending));
        when(holidayRepo.findByDateBetween(any(), any())).thenReturn(List.of(otherBranchHoliday));

        List<AttendanceLeaveDashboardResponse> rows = useCase.execute(
                "emp@example.com", today.getMonthValue(), today.getYear());

        AttendanceLeaveDashboardResponse match = rows.stream()
                .filter(r -> r.getDate().equals(targetDay))
                .findFirst()
                .orElseThrow();

        assertNotEquals("LEAVE", match.getStatus());
        assertNotEquals("HOLIDAY", match.getStatus());
        if (targetDay.isAfter(today)) {
            assertNotEquals("ABSENT", match.getStatus());
        }
    }
}
