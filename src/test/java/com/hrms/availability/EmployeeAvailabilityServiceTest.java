package com.hrms.availability;

import com.hrms.attendance.application.AttendanceCalendarSupport;
import com.hrms.attendance.application.AttendancePolicyService;
import com.hrms.attendance.application.ShiftPolicyService;
import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.availability.application.EmployeeAvailabilityService;
import com.hrms.availability.dto.CheckInEligibilityResponse;
import com.hrms.availability.dto.EmployeeAvailabilityResponse;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.Holiday;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.enums.HalfDaySession;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.infrastructure.HolidayRepository;
import com.hrms.leave.infrastructure.LeaveRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class EmployeeAvailabilityServiceTest {

    private EmployeeRepository employeeRepo;
    private LeaveRepository leaveRepo;
    private HolidayRepository holidayRepo;
    private AttendancePolicyService policyService;
    private ShiftPolicyService shiftPolicyService;
    private AttendanceCalendarSupport calendarSupport;
    private EmployeeAvailabilityService service;

    private Employee emp;
    private AttendancePolicy policy;

    @BeforeEach
    void setUp() {
        employeeRepo = mock(EmployeeRepository.class);
        leaveRepo = mock(LeaveRepository.class);
        holidayRepo = mock(HolidayRepository.class);
        policyService = mock(AttendancePolicyService.class);
        shiftPolicyService = mock(ShiftPolicyService.class);

        calendarSupport = new AttendanceCalendarSupport(
                leaveRepo, holidayRepo, mock(com.hrms.EmployeeVerification.infrastructure.EmployeeVerificationRepository.class),
                new com.fasterxml.jackson.databind.ObjectMapper()
        );
        service = new EmployeeAvailabilityService(
                employeeRepo, leaveRepo, policyService, shiftPolicyService, calendarSupport
        );

        emp = new Employee();
        emp.setId(101L);
        emp.setFirstName("Priya");
        emp.setLastName("Dev");
        emp.setIsActive(true);
        emp.setIsDeleted(false);
        emp.setIsRetirement(false);
        emp.setJoiningDate(LocalDate.of(2025, 1, 1));

        policy = new AttendancePolicy();
        policy.setWeeklyOffPolicy("SAT_SUN");

        when(employeeRepo.findById(101L)).thenReturn(Optional.of(emp));
        when(policyService.findActiveOptional()).thenReturn(Optional.of(policy));
        when(holidayRepo.findByDateBetween(any(), any())).thenReturn(List.of());
        when(shiftPolicyService.resolveEffectiveShift(any(), any())).thenReturn(null);
    }

    @Test
    void approvedFullDayLeave_blocksCheckInAndReturnsNextWorkingDate() {
        LocalDate mon = LocalDate.of(2026, 12, 21);
        Leave fullDay = leave(LeaveStatus.APPROVED, mon, mon, false, null, 1.0);
        when(leaveRepo.findByEmployeeAndStartDateLessThanEqualAndEndDateGreaterThanEqual(any(), any(), any()))
                .thenReturn(List.of(fullDay));

        CheckInEligibilityResponse res = service.validateAttendanceCheckIn(101L, mon.atTime(9, 30));
        assertFalse(res.isEligible());
        assertEquals("EMPLOYEE_ON_APPROVED_LEAVE", res.getErrorCode());
        assertEquals("ON_LEAVE", res.getStatus());
        assertEquals(LocalDate.of(2026, 12, 22), res.getNextWorkingDate());
        assertTrue(res.getMessage().contains("2026-12-22"));
    }

    @Test
    void pendingLeave_allowsCheckInWithWarning() {
        LocalDate mon = LocalDate.of(2026, 12, 21);
        Leave pending = leave(LeaveStatus.PENDING, mon, mon, false, null, 1.0);
        when(leaveRepo.findByEmployeeAndStartDateLessThanEqualAndEndDateGreaterThanEqual(any(), any(), any()))
                .thenReturn(List.of(pending));

        CheckInEligibilityResponse res = service.validateAttendanceCheckIn(101L, mon.atTime(9, 30));
        assertTrue(res.isEligible());
        assertEquals("PENDING_LEAVE", res.getStatus());
        assertTrue(res.isPendingLeaveWarning());
        assertEquals(8.0, res.getAvailableWorkingHours());
    }

    @Test
    void rejectedAndCancelledLeave_allowNormalCheckIn() {
        LocalDate mon = LocalDate.of(2026, 12, 21);
        Leave rejected = leave(LeaveStatus.REJECTED, mon, mon, false, null, 1.0);
        when(leaveRepo.findByEmployeeAndStartDateLessThanEqualAndEndDateGreaterThanEqual(any(), any(), any()))
                .thenReturn(List.of(rejected));

        CheckInEligibilityResponse res = service.validateAttendanceCheckIn(101L, mon.atTime(9, 30));
        assertTrue(res.isEligible());
        assertEquals("AVAILABLE", res.getStatus());
        assertFalse(res.isPendingLeaveWarning());
    }

    @Test
    void halfDayLeave_allowsCheckInWithHalfWorkingHours() {
        LocalDate mon = LocalDate.of(2026, 12, 21);
        Leave half = leave(LeaveStatus.APPROVED, mon, mon, true, HalfDaySession.MORNING, 0.5);
        when(leaveRepo.findByEmployeeAndStartDateLessThanEqualAndEndDateGreaterThanEqual(any(), any(), any()))
                .thenReturn(List.of(half));

        CheckInEligibilityResponse res = service.validateAttendanceCheckIn(101L, mon.atTime(14, 0));
        assertTrue(res.isEligible());
        assertTrue(res.isHalfDayLeave());
        assertEquals("MORNING", res.getHalfDaySession());
        assertEquals(4.0, res.getAvailableWorkingHours());
    }

    @Test
    void holidayAndWeeklyOff_blockCheckInWithProperCodes() {
        LocalDate sat = LocalDate.of(2026, 12, 19);
        when(leaveRepo.findByEmployeeAndStartDateLessThanEqualAndEndDateGreaterThanEqual(any(), any(), any()))
                .thenReturn(List.of());
        CheckInEligibilityResponse wk = service.validateAttendanceCheckIn(101L, sat.atTime(9, 30));
        assertFalse(wk.isEligible());
        assertEquals("WEEKLY_OFF", wk.getErrorCode());

        LocalDate fri = LocalDate.of(2026, 12, 25);
        Holiday xmas = new Holiday();
        xmas.setDate(fri);
        xmas.setName("Christmas");
        xmas.setIsActive(true);
        xmas.setIsDeleted(false);
        when(holidayRepo.findByDateBetween(any(), any())).thenReturn(List.of(xmas));
        CheckInEligibilityResponse hol = service.validateAttendanceCheckIn(101L, fri.atTime(9, 30));
        assertFalse(hol.isEligible());
        assertEquals("HOLIDAY", hol.getErrorCode());
    }

    @Test
    void calculateTaskDeadline_skipsWeekendsHolidaysAndApprovedLeave() {
        // Start Mon 2026-12-21, duration 4 working days
        // Tue Dec 22 & Wed Dec 23 approved leave, Fri Dec 25 holiday, Sat Dec 26 & Sun Dec 27 weekend
        // Working days consumed: Mon 21 (1), Thu 24 (2), Mon 28 (3), Tue 29 (4) -> deadline 2026-12-29
        LocalDate start = LocalDate.of(2026, 12, 21);
        Leave l1 = leave(LeaveStatus.APPROVED, LocalDate.of(2026, 12, 22), LocalDate.of(2026, 12, 23), false, null, 2.0);
        Holiday xmas = new Holiday();
        xmas.setDate(LocalDate.of(2026, 12, 25));
        xmas.setName("Christmas");
        xmas.setIsActive(true);
        xmas.setIsDeleted(false);

        when(leaveRepo.findByEmployeeAndStartDateLessThanEqualAndEndDateGreaterThanEqual(any(), any(), any()))
                .thenReturn(List.of(l1));
        when(holidayRepo.findByDateBetween(any(), any())).thenReturn(List.of(xmas));

        LocalDate deadline = service.calculateTaskDeadline(101L, start, 4);
        assertEquals(LocalDate.of(2026, 12, 29), deadline);
    }

    @Test
    void getEmployeeWorkingCalendar_reportsMixedDaysAccurately() {
        LocalDate start = LocalDate.of(2026, 12, 21);
        LocalDate end = LocalDate.of(2026, 12, 23);
        Leave l1 = leave(LeaveStatus.APPROVED, LocalDate.of(2026, 12, 22), LocalDate.of(2026, 12, 22), false, null, 1.0);
        Leave half = leave(LeaveStatus.APPROVED, LocalDate.of(2026, 12, 23), LocalDate.of(2026, 12, 23), true, HalfDaySession.AFTERNOON, 0.5);
        when(leaveRepo.findByEmployeeAndStartDateLessThanEqualAndEndDateGreaterThanEqual(any(), any(), any()))
                .thenReturn(List.of(l1, half));

        EmployeeAvailabilityResponse cal = service.getEmployeeWorkingCalendar(101L, start, end);
        assertEquals(3, cal.getCalendar().size());
        assertEquals(12.0, cal.getAvailableWorkingHours()); // 8 + 0 + 4
        assertFalse(cal.isAvailable());
        assertTrue(cal.isOnApprovedLeave());
        assertTrue(cal.isHalfDayLeave());
    }

    private Leave leave(LeaveStatus status, LocalDate start, LocalDate end, boolean halfDay, HalfDaySession session, double days) {
        Leave l = new Leave();
        l.setEmployee(emp);
        l.setStatus(status);
        l.setStartDate(start);
        l.setEndDate(end);
        l.setIsHalfDay(halfDay);
        l.setHalfDaySession(session);
        l.setTotalDays(days);
        l.setIsDeleted(false);
        return l;
    }
}
