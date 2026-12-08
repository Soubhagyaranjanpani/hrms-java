package com.hrms.attendance;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.EmployeeVerification.domain.EmployeeVerificationRequest;
import com.hrms.EmployeeVerification.domain.VerificationStatus;
import com.hrms.EmployeeVerification.infrastructure.EmployeeVerificationRepository;
import com.hrms.attendance.application.*;
import com.hrms.attendance.domain.Attendance;
import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.attendance.domain.AttendanceStatus;
import com.hrms.attendance.dto.AttendanceLeaveDashboardResponse;
import com.hrms.attendance.dto.AttendanceSummaryResponse;
import com.hrms.attendance.engine.AttendancePolicyEngine;
import com.hrms.attendance.infrastructure.AttendancePolicyRepository;
import com.hrms.attendance.infrastructure.AttendanceRepository;
import com.hrms.attendance.infrastructure.ShiftMasterRepository;
import com.hrms.common.dto.response.ApiResponse;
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
class Phase4IntegrationTest {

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

        Branch branch = new Branch();
        branch.setId(1L);

        emp = new Employee();
        emp.setId(10L);
        emp.setEmail("user@example.com");
        emp.setFirstName("User");
        emp.setIsActive(true);
        emp.setIsDeleted(false);
        emp.setIsRetirement(false);
        emp.setBranch(branch);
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
        policy.setWeeklyOffPolicy("SAT_SUN");
        policy.setIsActive(true);
    }

    @Test
    void checkIn_blocksFullDayApprovedLeave_holiday_weeklyOff_butAllowsHalfDayLeaveAndPendingLeave() {
        LocalDate tuesday = LocalDate.of(2026, 12, 8);
        LocalDateTime tuesdayMorning = LocalDateTime.of(tuesday, LocalTime.of(9, 5));

        when(employeeRepo.findByEmail("user@example.com")).thenReturn(Optional.of(emp));
        when(policyRepo.findFirstByIsActiveTrueOrderByIdDesc()).thenReturn(Optional.of(policy));

        // 1. Holiday blocks check-in
        Holiday companyHoliday = new Holiday();
        companyHoliday.setDate(tuesday);
        companyHoliday.setIsActive(true);
        companyHoliday.setIsDeleted(false);
        when(holidayRepo.findByDateBetween(tuesday, tuesday)).thenReturn(List.of(companyHoliday));

        ApiResponse<String> holidayRes = checkInAt(tuesdayMorning).execute("user@example.com", "GS");
        assertEquals("FAILURE", holidayRes.getStatuss());
        assertTrue(holidayRes.getMessage().toLowerCase().contains("holiday"));

        // 2. Weekly off blocks check-in (Saturday)
        LocalDate saturday = LocalDate.of(2026, 12, 5);
        when(holidayRepo.findByDateBetween(saturday, saturday)).thenReturn(List.of());
        ApiResponse<String> weekendRes = checkInAt(LocalDateTime.of(saturday, LocalTime.of(9, 5)))
                .execute("user@example.com", "GS");
        assertEquals("FAILURE", weekendRes.getStatuss());
        assertTrue(weekendRes.getMessage().toLowerCase().contains("weekly off"));

        // 3. Full-day APPROVED leave blocks check-in
        when(holidayRepo.findByDateBetween(tuesday, tuesday)).thenReturn(List.of());
        Leave approvedFull = new Leave();
        approvedFull.setStatus(LeaveStatus.APPROVED);
        approvedFull.setIsDeleted(false);
        approvedFull.setIsHalfDay(false);
        approvedFull.setStartDate(tuesday);
        approvedFull.setEndDate(tuesday);
        when(leaveRepo.findByEmployeeAndStartDateLessThanEqualAndEndDateGreaterThanEqual(emp, tuesday, tuesday))
                .thenReturn(List.of(approvedFull));

        ApiResponse<String> fullLeaveRes = checkInAt(tuesdayMorning).execute("user@example.com", "GS");
        assertEquals("FAILURE", fullLeaveRes.getStatuss());
        assertTrue(fullLeaveRes.getMessage().toLowerCase().contains("approved leave"));

        // 4. Half-day APPROVED leave permits check-in as HALF_DAY
        Leave halfDay = new Leave();
        halfDay.setStatus(LeaveStatus.APPROVED);
        halfDay.setIsDeleted(false);
        halfDay.setIsHalfDay(true);
        halfDay.setHalfDaySession(HalfDaySession.MORNING);
        halfDay.setStartDate(tuesday);
        halfDay.setEndDate(tuesday);
        when(leaveRepo.findByEmployeeAndStartDateLessThanEqualAndEndDateGreaterThanEqual(emp, tuesday, tuesday))
                .thenReturn(List.of(halfDay));
        when(attendanceRepo.findByEmployeeAndDateForUpdate(emp, tuesday)).thenReturn(Optional.empty());

        ApiResponse<String> halfRes = checkInAt(tuesdayMorning).execute("user@example.com", "GS");
        assertEquals("SUCCESS", halfRes.getStatuss());
        verify(attendanceRepo).saveAndFlush(argThat(a -> a.getStatus() == AttendanceStatus.HALF_DAY));

        // 5. PENDING / REJECTED leave does NOT block check-in
        reset(attendanceRepo);
        Leave rejected = new Leave();
        rejected.setStatus(LeaveStatus.REJECTED);
        rejected.setIsDeleted(false);
        rejected.setStartDate(tuesday);
        rejected.setEndDate(tuesday);
        when(leaveRepo.findByEmployeeAndStartDateLessThanEqualAndEndDateGreaterThanEqual(emp, tuesday, tuesday))
                .thenReturn(List.of(rejected));
        when(attendanceRepo.findByEmployeeAndDateForUpdate(emp, tuesday)).thenReturn(Optional.empty());

        ApiResponse<String> normalRes = checkInAt(tuesdayMorning).execute("user@example.com", "GS");
        assertEquals("SUCCESS", normalRes.getStatuss());
        verify(attendanceRepo).saveAndFlush(argThat(a -> a.getStatus() == AttendanceStatus.PRESENT));
    }

    @Test
    void markAbsent_respectsWeeklyOff_cutoff_approvedLeave_holiday_andClientSiteWork() {
        LocalDate tuesday = LocalDate.of(2026, 12, 8);

        // 1. Before cutoff (10:00 AM when shift is 09:00 and half-day cutoff is 13:00) -> skipped!
        when(policyRepo.findFirstByIsActiveTrueOrderByIdDesc()).thenReturn(Optional.of(policy));
        MarkAbsentUseCase earlyJob = markAbsentAt(LocalDateTime.of(tuesday, LocalTime.of(10, 0)));
        earlyJob.execute();
        verify(attendanceRepo, never()).save(any());

        // 2. Weekly off -> skipped!
        LocalDate sunday = LocalDate.of(2026, 12, 6);
        markAbsentAt(LocalDateTime.of(sunday, LocalTime.of(15, 0))).execute();
        verify(attendanceRepo, never()).save(any());

        // 3. Past cutoff on working day -> skips approved leave, branch holiday, and approved client-site
        Employee absentEmp = new Employee();
        absentEmp.setId(20L);
        absentEmp.setIsActive(true);
        absentEmp.setIsDeleted(false);
        absentEmp.setIsRetirement(false);
        absentEmp.setJoiningDate(LocalDate.of(2026, 1, 1));

        Employee clientSiteEmp = new Employee();
        clientSiteEmp.setId(30L);
        clientSiteEmp.setIsActive(true);
        clientSiteEmp.setIsDeleted(false);
        clientSiteEmp.setIsRetirement(false);

        Employee leaveEmp = new Employee();
        leaveEmp.setId(40L);
        leaveEmp.setIsActive(true);
        leaveEmp.setIsDeleted(false);
        leaveEmp.setIsRetirement(false);

        Leave approvedLeave = new Leave();
        approvedLeave.setEmployee(leaveEmp);
        approvedLeave.setStatus(LeaveStatus.APPROVED);
        approvedLeave.setIsDeleted(false);
        approvedLeave.setStartDate(tuesday);
        approvedLeave.setEndDate(tuesday);

        EmployeeVerificationRequest clientReq = new EmployeeVerificationRequest();
        clientReq.setEmployee(clientSiteEmp);
        clientReq.setStatus(VerificationStatus.APPROVED);
        clientReq.setIsDeleted(false);
        clientReq.setDatesJson("[\"2026-12-08\"]");

        when(employeeRepo.findByIsActiveTrueAndIsDeletedFalse())
                .thenReturn(List.of(absentEmp, clientSiteEmp, leaveEmp));
        when(attendanceRepo.findEmployeeIdsWithAttendanceOnDate(tuesday)).thenReturn(List.of());
        when(holidayRepo.findByDateBetween(tuesday, tuesday)).thenReturn(List.of());
        when(leaveRepo.findByStatusAndIsDeletedFalse(LeaveStatus.APPROVED)).thenReturn(List.of(approvedLeave));
        when(verificationRepo.findByStatusAndIsDeletedFalseOrderByCreatedAtDesc(VerificationStatus.APPROVED))
                .thenReturn(List.of(clientReq));

        when(attendanceRepo.findByEmployeeAndDateForUpdate(absentEmp, tuesday)).thenReturn(Optional.empty());
        markAbsentAt(LocalDateTime.of(tuesday, LocalTime.of(14, 0))).execute();
        verify(attendanceRepo, times(1)).saveAndFlush(argThat(a -> a.getEmployee().getId().equals(20L)
                && a.getStatus() == AttendanceStatus.ABSENT));
    }

    @Test
    void summaryAndDashboard_recognizeClientSiteWork_weeklyOffPolicy_andHalfDayLeaves() {
        LocalDate start = LocalDate.of(2026, 12, 1);
        LocalDate end = LocalDate.of(2026, 12, 31);
        LocalDate dec6Sunday = LocalDate.of(2026, 12, 6);
        LocalDate dec5Saturday = LocalDate.of(2026, 12, 5);
        LocalDate dec7Monday = LocalDate.of(2026, 12, 7);
        LocalDate dec8Tuesday = LocalDate.of(2026, 12, 8);

        policy.setWeeklyOffPolicy("SUN_ONLY"); // Saturday is a working day!

        EmployeeVerificationRequest approvedSite = new EmployeeVerificationRequest();
        approvedSite.setEmployee(emp);
        approvedSite.setStatus(VerificationStatus.APPROVED);
        approvedSite.setIsDeleted(false);
        approvedSite.setDatesJson("[\"2026-12-07\"]");

        EmployeeVerificationRequest pendingSite = new EmployeeVerificationRequest();
        pendingSite.setEmployee(emp);
        pendingSite.setStatus(VerificationStatus.PENDING_VERIFICATION);
        pendingSite.setIsDeleted(false);
        pendingSite.setDatesJson("[\"2026-12-08\"]");

        Leave halfLeave = new Leave();
        halfLeave.setEmployee(emp);
        halfLeave.setStatus(LeaveStatus.APPROVED);
        halfLeave.setIsDeleted(false);
        halfLeave.setIsHalfDay(true);
        halfLeave.setStartDate(dec5Saturday);
        halfLeave.setEndDate(dec5Saturday);
        LeaveType cl = new LeaveType();
        cl.setName("CL");
        halfLeave.setLeaveType(cl);

        Attendance satPunch = new Attendance();
        satPunch.setDate(dec5Saturday);
        satPunch.setCheckIn(LocalTime.of(9, 0));
        satPunch.setCheckOut(LocalTime.of(13, 0));
        satPunch.setWorkingHours(4.0);
        satPunch.setStatus(AttendanceStatus.HALF_DAY);

        when(employeeRepo.findByEmail("user@example.com")).thenReturn(Optional.of(emp));
        when(policyRepo.findFirstByIsActiveTrueOrderByIdDesc()).thenReturn(Optional.of(policy));
        when(attendanceRepo.findByEmployeeAndDateBetweenAndIsDeletedFalse(emp, start, end))
                .thenReturn(List.of(satPunch));
        when(leaveRepo.findByEmployeeAndStartDateLessThanEqualAndEndDateGreaterThanEqual(emp, end, start))
                .thenReturn(List.of(halfLeave));
        when(holidayRepo.findByDateBetween(start, end)).thenReturn(List.of());
        when(verificationRepo.findByEmployee_IdAndIsDeletedFalseOrderByCreatedAtDesc(10L))
                .thenReturn(List.of(approvedSite, pendingSite));

        GetAttendanceLeaveDashboardUseCase dashUc = new GetAttendanceLeaveDashboardUseCase(
                attendanceRepo, employeeRepo, policyService, calendarSupport) {
            @Override
            protected LocalDate currentDate() {
                return LocalDate.of(2026, 12, 10);
            }
        };

        List<AttendanceLeaveDashboardResponse> rows = dashUc.execute("user@example.com", 12, 2026);
        assertEquals("HALF_DAY", statusOn(rows, dec5Saturday));
        assertEquals("WEEKEND", statusOn(rows, dec6Sunday));
        assertEquals("PRESENT", statusOn(rows, dec7Monday)); // approved client-site
        assertEquals("ABSENT", statusOn(rows, dec8Tuesday));  // pending client-site NOT approved
        assertEquals("PENDING", statusOn(rows, LocalDate.of(2026, 12, 15))); // future

        GetAttendanceSummaryUseCase sumUc = new GetAttendanceSummaryUseCase(
                attendanceRepo, employeeRepo, policyService, calendarSupport) {
            @Override
            protected LocalDate currentDate() {
                return LocalDate.of(2026, 12, 10);
            }
        };
        AttendanceSummaryResponse summary = sumUc.execute("user@example.com", 12, 2026);
        assertEquals(1, summary.getPresentDays());
        assertEquals(1, summary.getHalfDays());
        assertEquals(0, summary.getLeaveDays());
        assertEquals(4.0, summary.getTotalWorkingHours());
    }

    private String statusOn(List<AttendanceLeaveDashboardResponse> rows, LocalDate d) {
        return rows.stream().filter(r -> d.equals(r.getDate())).findFirst().orElseThrow().getStatus();
    }

    private CheckInUseCase checkInAt(LocalDateTime fixedNow) {
        return new CheckInUseCase(
                attendanceRepo, employeeRepo, policyService, shiftPolicyService, policyEngine, calendarSupport) {
            @Override
            protected LocalDateTime currentDateTime() {
                return fixedNow;
            }
        };
    }

    private MarkAbsentUseCase markAbsentAt(LocalDateTime fixedNow) {
        return new MarkAbsentUseCase(
                employeeRepo, attendanceRepo, policyService, shiftPolicyService, policyEngine, calendarSupport, null) {
            @Override
            protected LocalDateTime currentDateTime() {
                return fixedNow;
            }
        };
    }
}
