package com.hrms.attendance;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.EmployeeVerification.infrastructure.EmployeeVerificationRepository;
import com.hrms.attendance.application.AttendanceCalendarSupport;
import com.hrms.attendance.application.AttendancePolicyService;
import com.hrms.attendance.application.CheckInUseCase;
import com.hrms.attendance.application.CheckOutUseCase;
import com.hrms.attendance.application.CloseAttendanceDayUseCase;
import com.hrms.attendance.application.ShiftPolicyService;
import com.hrms.attendance.domain.Attendance;
import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.attendance.domain.AttendanceStatus;
import com.hrms.attendance.domain.ShiftMaster;
import com.hrms.attendance.dto.ShiftResponse;
import com.hrms.attendance.engine.AttendancePolicyEngine;
import com.hrms.attendance.infrastructure.AttendancePolicyRepository;
import com.hrms.attendance.infrastructure.AttendanceRepository;
import com.hrms.attendance.infrastructure.ShiftMasterRepository;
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

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class Phase3EngineTest {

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
    private Employee employee;
    private AttendancePolicy policy;

    @BeforeEach
    void setUp() {
        policyService = new AttendancePolicyService(policyRepo);
        shiftPolicyService = new ShiftPolicyService(policyRepo, shiftRepo);
        policyEngine = new AttendancePolicyEngine();
        calendarSupport = new AttendanceCalendarSupport(
                leaveRepo, holidayRepo, verificationRepo, new ObjectMapper());

        employee = new Employee();
        employee.setId(1L);
        employee.setEmail("dev@example.com");
        employee.setFirstName("Dev");
        employee.setIsActive(true);
        employee.setIsDeleted(false);
        employee.setIsRetirement(false);

        policy = new AttendancePolicy();
        policy.setId(1L);
        policy.setName("Enterprise Policy");
        policy.setShiftCode("GS");
        policy.setShiftStart(LocalTime.of(10, 0));
        policy.setShiftEnd(LocalTime.of(18, 30));
        policy.setGraceMinutes(15);
        policy.setHalfDayThresholdHours(4);
        policy.setFullDayHours(8);
        policy.setBreakMinutes(30);
        policy.setCheckInBeforeMinutes(30);
        policy.setEnforceCheckOutAfterShift(true);
        policy.setCheckOutGraceMinutes(10);
        policy.setAllowOvertime(true);
        policy.setIsActive(true);
    }

    @Test
    void shiftPolicyService_prefersShiftMasterAndHonorsActivePolicyShiftInMyShift() {
        ShiftMaster customMs = ShiftMaster.builder()
                .id(2L)
                .code("MS")
                .name("Custom Morning Shift")
                .startTime(LocalTime.of(7, 0))
                .endTime(LocalTime.of(15, 0))
                .durationHours(8.0)
                .breakMinutes(30)
                .graceMinutes(10)
                .isNightShift(false)
                .isActive(true)
                .build();

        policy.setShiftCode("MS");
        when(policyRepo.findFirstByIsActiveTrueOrderByIdDesc()).thenReturn(Optional.of(policy));
        when(shiftRepo.findByCodeIgnoreCaseAndIsActiveTrue("MS")).thenReturn(Optional.of(customMs));

        ShiftResponse myShift = shiftPolicyService.getMyShift("dev@example.com", null);
        assertEquals("MS", myShift.getCode());
        assertEquals(LocalTime.of(7, 0), myShift.getStartTime());
        assertEquals("Custom Morning Shift", myShift.getName());
    }

    @Test
    void shiftPolicyService_rejectsInactiveAndUnknownShifts() {
        ShiftMaster inactive = ShiftMaster.builder()
                .code("OLD")
                .name("Old Shift")
                .startTime(LocalTime.of(8, 0))
                .endTime(LocalTime.of(16, 0))
                .isActive(false)
                .build();

        when(shiftRepo.findByCodeIgnoreCase("OLD")).thenReturn(Optional.of(inactive));
        assertThrows(IllegalStateException.class,
                () -> shiftPolicyService.resolveEffectiveShift("OLD", policy));

        when(shiftRepo.findByCodeIgnoreCase("BAD_CODE")).thenReturn(Optional.empty());
        assertThrows(IllegalArgumentException.class,
                () -> shiftPolicyService.resolveEffectiveShift("BAD_CODE", policy));
    }

    @Test
    void checkIn_validatesWindow_grace_and_lateHalfDay() {
        ShiftMaster custom = ShiftMaster.builder()
                .code("GS")
                .name("Custom 10-6:30")
                .startTime(LocalTime.of(10, 0))
                .endTime(LocalTime.of(18, 30))
                .durationHours(8.5)
                .breakMinutes(30)
                .graceMinutes(15)
                .isNightShift(false)
                .isActive(true)
                .build();

        when(employeeRepo.findByEmail("dev@example.com")).thenReturn(Optional.of(employee));
        when(policyRepo.findFirstByIsActiveTrueOrderByIdDesc()).thenReturn(Optional.of(policy));
        when(shiftRepo.findByCodeIgnoreCase("GS")).thenReturn(Optional.of(custom));

        // 1. 61 minutes early (08:59 < 09:00 for 10:00 shift) -> Rejected!
        CheckInUseCase tooEarlyUc = fixedCheckIn(LocalDateTime.of(2026, 12, 8, 8, 59));
        ApiResponse<String> earlyRes = tooEarlyUc.execute("dev@example.com", "GS");
        assertEquals("FAILURE", earlyRes.getStatuss());
        assertTrue(earlyRes.getMessage().contains("09:00"));

        // 2. Exactly 60 minutes early (09:00) -> Allowed!
        when(attendanceRepo.findByEmployeeAndDateForUpdate(employee, LocalDate.of(2026, 12, 8)))
                .thenReturn(Optional.empty());
        CheckInUseCase exactOpenUc = fixedCheckIn(LocalDateTime.of(2026, 12, 8, 9, 0));
        ApiResponse<String> exactOpenRes = exactOpenUc.execute("dev@example.com", "GS");
        assertEquals("SUCCESS", exactOpenRes.getStatuss());

        // 3. Within grace period (10:10 <= 10:15) -> PRESENT, isLate=false
        reset(attendanceRepo);
        when(attendanceRepo.findByEmployeeAndDateForUpdate(employee, LocalDate.of(2026, 12, 8)))
                .thenReturn(Optional.empty());
        CheckInUseCase graceUc = fixedCheckIn(LocalDateTime.of(2026, 12, 8, 10, 10));
        ApiResponse<String> graceRes = graceUc.execute("dev@example.com", "GS");
        assertEquals("SUCCESS", graceRes.getStatuss());
        verify(attendanceRepo).saveAndFlush(argThat(a ->
                a.getStatus() == AttendanceStatus.PRESENT && Boolean.FALSE.equals(a.getIsLate())));

        // 4. After grace period (10:25 > 10:15, before half-day cutoff) -> PRESENT, isLate=true
        reset(attendanceRepo);
        when(attendanceRepo.findByEmployeeAndDateForUpdate(employee, LocalDate.of(2026, 12, 8)))
                .thenReturn(Optional.empty());
        CheckInUseCase lateUc = fixedCheckIn(LocalDateTime.of(2026, 12, 8, 10, 25));
        ApiResponse<String> lateRes = lateUc.execute("dev@example.com", "GS");
        assertEquals("SUCCESS", lateRes.getStatuss());
        verify(attendanceRepo).saveAndFlush(argThat(a ->
                a.getStatus() == AttendanceStatus.PRESENT && Boolean.TRUE.equals(a.getIsLate())));

        // 5. After half-day cutoff (14:30 > 14:00) -> HALF_DAY, isLate=true
        reset(attendanceRepo);
        when(attendanceRepo.findByEmployeeAndDateForUpdate(employee, LocalDate.of(2026, 12, 8)))
                .thenReturn(Optional.empty());
        CheckInUseCase veryLateUc = fixedCheckIn(LocalDateTime.of(2026, 12, 8, 14, 30));
        ApiResponse<String> veryLateRes = veryLateUc.execute("dev@example.com", "GS");
        assertEquals("SUCCESS", veryLateRes.getStatuss());
        verify(attendanceRepo).saveAndFlush(argThat(a ->
                a.getStatus() == AttendanceStatus.HALF_DAY && Boolean.TRUE.equals(a.getIsLate())));

        // 6. After shift end (19:00 > 18:30) -> FAILURE
        CheckInUseCase closedUc = fixedCheckIn(LocalDateTime.of(2026, 12, 8, 19, 0));
        ApiResponse<String> closedRes = closedUc.execute("dev@example.com", "GS");
        assertEquals("FAILURE", closedRes.getStatuss());
    }

    @Test
    void checkOut_allowsEarlyCheckoutWithThresholdStatus_andOvertimeDisabled() {
        ShiftMaster gs = ShiftMaster.builder()
                .code("GS")
                .name("General Shift")
                .startTime(LocalTime.of(9, 0))
                .endTime(LocalTime.of(18, 0))
                .durationHours(9.0)
                .breakMinutes(60)
                .graceMinutes(15)
                .isNightShift(false)
                .isActive(true)
                .build();

        Attendance att = new Attendance();
        att.setId(100L);
        att.setEmployee(employee);
        att.setDate(LocalDate.of(2026, 12, 8));
        att.setCheckIn(LocalTime.of(9, 0));

        when(employeeRepo.findByEmail("dev@example.com")).thenReturn(Optional.of(employee));
        when(policyRepo.findFirstByIsActiveTrueOrderByIdDesc()).thenReturn(Optional.of(policy));
        when(shiftRepo.findByCodeIgnoreCase("GS")).thenReturn(Optional.of(gs));
        when(attendanceRepo.findByEmployeeAndDateForUpdate(employee, LocalDate.of(2026, 12, 8)))
                .thenReturn(Optional.of(att));

        // 1. Early checkout before half-day (09:00 -> 11:00 = 2.0h < 4.0h) -> allowed, ABSENT, preserves times/hours
        CheckOutUseCase earlyUc = fixedCheckOut(LocalDateTime.of(2026, 12, 8, 11, 0));
        ApiResponse<String> earlyRes = earlyUc.execute("dev@example.com", "GS");
        assertEquals("SUCCESS", earlyRes.getStatuss());
        assertEquals(LocalTime.of(9, 0), att.getCheckIn());
        assertEquals(LocalTime.of(11, 0), att.getCheckOut());
        assertEquals(2.0, att.getWorkingHours());
        assertEquals(AttendanceStatus.ABSENT, att.getStatus());
        assertTrue(Boolean.TRUE.equals(att.getIsEarlyExit()));

        // Duplicate checkout immediately after -> FAILURE ("Already checked out")
        ApiResponse<String> dupRes = earlyUc.execute("dev@example.com", "GS");
        assertEquals("FAILURE", dupRes.getStatuss());
        assertEquals("Already checked out", dupRes.getMessage());

        // 2. Half-day early checkout (09:00 -> 13:00 -> 4.0h >= 4.0h && < 8.0h) -> HALF_DAY
        Attendance halfAtt = new Attendance();
        halfAtt.setId(101L);
        halfAtt.setEmployee(employee);
        halfAtt.setDate(LocalDate.of(2026, 12, 8));
        halfAtt.setCheckIn(LocalTime.of(9, 0));
        when(attendanceRepo.findByEmployeeAndDateForUpdate(employee, LocalDate.of(2026, 12, 8)))
                .thenReturn(Optional.of(halfAtt));
        CheckOutUseCase halfUc = fixedCheckOut(LocalDateTime.of(2026, 12, 8, 13, 0));
        ApiResponse<String> halfRes = halfUc.execute("dev@example.com", "GS");
        assertEquals("SUCCESS", halfRes.getStatuss());
        assertEquals(4.0, halfAtt.getWorkingHours());
        assertEquals(AttendanceStatus.HALF_DAY, halfAtt.getStatus());
        assertTrue(Boolean.TRUE.equals(halfAtt.getIsEarlyExit()));

        // 3. Overtime disabled -> 20:00 checkout gives 11.0h PRESENT and 0.0 overtime
        Attendance fullAtt = new Attendance();
        fullAtt.setId(102L);
        fullAtt.setEmployee(employee);
        fullAtt.setDate(LocalDate.of(2026, 12, 8));
        fullAtt.setCheckIn(LocalTime.of(9, 0));
        when(attendanceRepo.findByEmployeeAndDateForUpdate(employee, LocalDate.of(2026, 12, 8)))
                .thenReturn(Optional.of(fullAtt));
        policy.setAllowOvertime(false);
        CheckOutUseCase otDisabledUc = fixedCheckOut(LocalDateTime.of(2026, 12, 8, 20, 0));
        ApiResponse<String> okRes = otDisabledUc.execute("dev@example.com", "GS");
        assertEquals("SUCCESS", okRes.getStatuss());
        assertEquals(11.0, fullAtt.getWorkingHours());
        assertEquals(0.0, fullAtt.getOvertimeHours());
        assertEquals(AttendanceStatus.PRESENT, fullAtt.getStatus());
        assertFalse(Boolean.TRUE.equals(fullAtt.getIsEarlyExit()));

        // 4. Short 6h shift when DB policy fullDayHours matches 5h -> 6.0h resolves PRESENT
        AttendancePolicy shortShiftPolicy = new AttendancePolicy();
        shortShiftPolicy.setHalfDayThresholdHours(3);
        shortShiftPolicy.setFullDayHours(5);
        AttendancePolicyEngine.EffectiveRules s39Rules = policyEngine.resolveEffectiveRules(
                shortShiftPolicy,
                new ShiftPolicyService.ResolvedShift("S39", "3-9 Shift",
                        LocalTime.of(15, 0), LocalTime.of(21, 0), 6.0, 30, 10, false)
        );
        Attendance s39Att = new Attendance();
        s39Att.setDate(LocalDate.of(2026, 12, 8));
        s39Att.setCheckIn(LocalTime.of(15, 0));
        s39Att.setCheckOut(LocalTime.of(21, 0));
        policyEngine.applyCheckOut(s39Att, s39Rules);
        assertEquals(6.0, s39Att.getWorkingHours());
        assertEquals(AttendanceStatus.PRESENT, s39Att.getStatus());
    }

    @Test
    void mandatoryDutyHoursRule_earlyCheckInClamped_unroundedThresholds_andOvernight() {
        ShiftMaster custom = ShiftMaster.builder()
                .code("DAY10")
                .name("Day 10-6:30")
                .startTime(LocalTime.of(10, 0))
                .endTime(LocalTime.of(18, 30))
                .durationHours(8.5)
                .breakMinutes(30)
                .graceMinutes(15)
                .isNightShift(false)
                .isActive(true)
                .build();

        policy.setShiftCode("DAY10");
        policy.setHalfDayThresholdHours(4);
        policy.setFullDayHours(8);
        policy.setAllowOvertime(true);

        when(employeeRepo.findByEmail("dev@example.com")).thenReturn(Optional.of(employee));
        when(policyRepo.findFirstByIsActiveTrueOrderByIdDesc()).thenReturn(Optional.of(policy));
        when(shiftRepo.findByCodeIgnoreCase("DAY10")).thenReturn(Optional.of(custom));

        // 1. Prompt example: Check-in 09:30, Check-out 18:30 on 10:00-18:30 shift -> 8.5h (NOT 9.0h)
        Attendance earlyCheckInAtt = new Attendance();
        earlyCheckInAtt.setId(301L);
        earlyCheckInAtt.setEmployee(employee);
        earlyCheckInAtt.setDate(LocalDate.of(2026, 12, 8));
        earlyCheckInAtt.setCheckIn(LocalTime.of(9, 30));
        when(attendanceRepo.findByEmployeeAndDateForUpdate(employee, LocalDate.of(2026, 12, 8)))
                .thenReturn(Optional.of(earlyCheckInAtt));

        ApiResponse<String> res1 = fixedCheckOut(LocalDateTime.of(2026, 12, 8, 18, 30))
                .execute("dev@example.com", "DAY10");
        assertEquals("SUCCESS", res1.getStatuss());
        assertEquals(LocalTime.of(9, 30), earlyCheckInAtt.getCheckIn());
        assertEquals(LocalTime.of(18, 30), earlyCheckInAtt.getCheckOut());
        assertEquals(8.5, earlyCheckInAtt.getWorkingHours());
        assertEquals(0.5, earlyCheckInAtt.getOvertimeHours());
        assertEquals(AttendanceStatus.PRESENT, earlyCheckInAtt.getStatus());

        // 2. Early check-in NEVER produces overtime on exact 8h shift (09:00-17:00, checkIn 08:00, checkOut 17:00)
        AttendancePolicyEngine.EffectiveRules exact8Rules = policyEngine.resolveEffectiveRules(
                policy,
                new ShiftPolicyService.ResolvedShift("S8", "Exact 8h Shift",
                        LocalTime.of(9, 0), LocalTime.of(17, 0), 8.0, 0, 10, false)
        );
        Attendance noOtAtt = new Attendance();
        noOtAtt.setDate(LocalDate.of(2026, 12, 8));
        noOtAtt.setCheckIn(LocalTime.of(8, 0));
        noOtAtt.setCheckOut(LocalTime.of(17, 0));
        policyEngine.applyCheckOut(noOtAtt, exact8Rules);
        assertEquals(8.0, noOtAtt.getWorkingHours());
        assertEquals(0.0, noOtAtt.getOvertimeHours());
        assertEquals(AttendanceStatus.PRESENT, noOtAtt.getStatus());

        // 3. Checkout before shift start (09:15 -> 09:45 on 10:00 shift) -> 0.0h & ABSENT
        Attendance beforeStartAtt = new Attendance();
        beforeStartAtt.setDate(LocalDate.of(2026, 12, 8));
        beforeStartAtt.setCheckIn(LocalTime.of(9, 15));
        beforeStartAtt.setCheckOut(LocalTime.of(9, 45));
        policyEngine.applyCheckOut(beforeStartAtt, policyEngine.resolveEffectiveRules(policy,
                shiftPolicyService.resolveEffectiveShift("DAY10", policy)));
        assertEquals(0.0, beforeStartAtt.getWorkingHours());
        assertEquals(0.0, beforeStartAtt.getOvertimeHours());
        assertEquals(AttendanceStatus.ABSENT, beforeStartAtt.getStatus());

        // 4. Unrounded boundary check: 10:00 -> 13:59:55 (3.9986h < 4.0h) -> ABSENT (never rounded up before classification)
        Attendance unroundedAtt = new Attendance();
        unroundedAtt.setDate(LocalDate.of(2026, 12, 8));
        unroundedAtt.setCheckIn(LocalTime.of(9, 45));
        unroundedAtt.setCheckOut(LocalTime.of(13, 59, 55));
        policyEngine.applyCheckOut(unroundedAtt, policyEngine.resolveEffectiveRules(policy,
                shiftPolicyService.resolveEffectiveShift("DAY10", policy)));
        assertEquals(AttendanceStatus.ABSENT, unroundedAtt.getStatus());

        // 5. Overnight shift early check-in + midnight checkout (22:00-06:00, checkIn 21:00 Dec 8, checkOut 06:00 Dec 9 -> 8.0h)
        Attendance overnightAtt = new Attendance();
        overnightAtt.setDate(LocalDate.of(2026, 12, 8));
        overnightAtt.setCheckIn(LocalTime.of(21, 0));
        overnightAtt.setCheckOut(LocalTime.of(6, 0));
        AttendancePolicyEngine.EffectiveRules nsRules = policyEngine.resolveEffectiveRules(
                policy,
                new ShiftPolicyService.ResolvedShift("NS", "Night Shift",
                        LocalTime.of(22, 0), LocalTime.of(6, 0), 8.0, 0, 15, true)
        );
        policyEngine.applyCheckOut(overnightAtt, nsRules, LocalDateTime.of(2026, 12, 9, 6, 0));
        assertEquals(8.0, overnightAtt.getWorkingHours());
        assertEquals(0.0, overnightAtt.getOvertimeHours());
        assertEquals(AttendanceStatus.PRESENT, overnightAtt.getStatus());
    }

    @Test
    void closeDay_doesNotPrematurelyCloseOvernightShift() {
        policy.setShiftCode("NS");
        policy.setShiftStart(LocalTime.of(22, 0));
        policy.setShiftEnd(LocalTime.of(6, 0));
        policy.setIsNightShift(true);

        ShiftMaster ns = ShiftMaster.builder()
                .code("NS")
                .name("Night Shift")
                .startTime(LocalTime.of(22, 0))
                .endTime(LocalTime.of(6, 0))
                .durationHours(8.0)
                .breakMinutes(45)
                .graceMinutes(15)
                .isNightShift(true)
                .isActive(true)
                .build();

        Attendance yesterdayOpen = new Attendance();
        yesterdayOpen.setId(201L);
        yesterdayOpen.setEmployee(employee);
        yesterdayOpen.setDate(LocalDate.now().minusDays(1));
        yesterdayOpen.setCheckIn(LocalTime.of(22, 0));

        when(policyRepo.findFirstByIsActiveTrueOrderByIdDesc()).thenReturn(Optional.of(policy));
        when(shiftRepo.findByCodeIgnoreCaseAndIsActiveTrue("NS")).thenReturn(Optional.of(ns));
        when(attendanceRepo.findOpenAttendancesByDate(LocalDate.now().minusDays(1)))
                .thenReturn(List.of(yesterdayOpen));
        when(attendanceRepo.findByIdForUpdate(201L)).thenReturn(Optional.of(yesterdayOpen));

        CloseAttendanceDayUseCase closeUc = new CloseAttendanceDayUseCase(
                attendanceRepo, policyService, shiftPolicyService, policyEngine, null);
        closeUc.execute();

        // Today's overnight open rows are never prematurely queried/closed, and missing checkouts are NOT fabricated
        verify(attendanceRepo, never()).findOpenAttendancesByDate(LocalDate.now());
        assertNull(yesterdayOpen.getCheckOut());
        verify(attendanceRepo, never()).save(any());
    }

    private CheckInUseCase fixedCheckIn(LocalDateTime fixedNow) {
        return new CheckInUseCase(
                attendanceRepo, employeeRepo, policyService, shiftPolicyService, policyEngine, calendarSupport) {
            @Override
            protected LocalDateTime currentDateTime() {
                return fixedNow;
            }
        };
    }

    private CheckOutUseCase fixedCheckOut(LocalDateTime fixedNow) {
        return new CheckOutUseCase(attendanceRepo, employeeRepo, policyService, shiftPolicyService, policyEngine) {
            @Override
            protected LocalDateTime currentDateTime() {
                return fixedNow;
            }
        };
    }
}
