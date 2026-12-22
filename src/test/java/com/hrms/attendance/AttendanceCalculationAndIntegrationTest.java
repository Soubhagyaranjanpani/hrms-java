package com.hrms.attendance;

import com.hrms.EmployeeVerification.application.ReviewVerificationUseCase;
import com.hrms.EmployeeVerification.domain.EmployeeVerificationRequest;
import com.hrms.EmployeeVerification.domain.VerificationStatus;
import com.hrms.EmployeeVerification.dto.VerificationReviewReq;
import com.hrms.EmployeeVerification.infrastructure.EmployeeVerificationRepository;
import com.hrms.attendance.application.AttendanceCalendarSupport;
import com.hrms.attendance.application.AttendancePolicyService;
import com.hrms.attendance.application.GetAttendanceSummaryUseCase;
import com.hrms.attendance.domain.Attendance;
import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.attendance.domain.AttendanceStatus;
import com.hrms.attendance.dto.AttendanceSummaryResponse;
import com.hrms.attendance.infrastructure.AttendanceRepository;
import com.hrms.employee.domain.Employee;
import com.hrms.master.domain.Role;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.enums.LeaveStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AttendanceCalculationAndIntegrationTest {

    @Mock AttendanceRepository attendanceRepo;
    @Mock EmployeeRepository employeeRepo;
    @Mock AttendancePolicyService policyService;
    @Mock AttendanceCalendarSupport calendarSupport;
    @Mock EmployeeVerificationRepository verificationRepo;

    private Employee makeEmployee(Long id, String email, String roleName) {
        Employee e = new Employee();
        e.setId(id);
        e.setEmail(email);
        e.setFirstName("Test");
        e.setLastName("User");
        e.setIsActive(true);
        e.setIsDeleted(false);
        e.setIsRetirement(false);
        e.setJoiningDate(LocalDate.of(2026, 1, 1));
        Role r = new Role();
        r.setName(roleName);
        e.setRole(r);
        return e;
    }

    private Attendance makeAtt(Employee emp, LocalDate date, AttendanceStatus status, Double hours, boolean isLate) {
        Attendance a = new Attendance();
        a.setEmployee(emp);
        a.setDate(date);
        a.setStatus(status);
        a.setWorkingHours(hours);
        a.setIsLate(isLate);
        a.setIsEarlyExit(false);
        a.setIsDeleted(false);
        if (status != AttendanceStatus.ABSENT && hours != null && hours > 0) {
            a.setCheckIn(LocalTime.of(9, isLate ? 30 : 0));
            a.setCheckOut(LocalTime.of(17, 30));
        }
        return a;
    }

    private GetAttendanceSummaryUseCase makeSummaryUseCase(LocalDate fixedToday) {
        return new GetAttendanceSummaryUseCase(attendanceRepo, employeeRepo, policyService, calendarSupport) {
            @Override
            protected LocalDate currentDate() {
                return fixedToday;
            }
        };
    }

    @Test
    void summary_matchesWeightedMath_andNeverDoubleCountsClientSiteOrHalfDaysAsAbsent() {
        // Dec 2026: Mon-Fri working days from Dec 1..21 = 15 elapsed working days
        // Dec 1-4: 4 Regular PRESENT (1 late)
        // Dec 7-9: 3 Client Site PRESENT (even if DB row was ABSENT, client site approval reconciles it!)
        // Dec 10-11, 14: 3 HALF_DAY
        // Dec 15-18, 21: 5 ABSENT
        // Total: Present = 7 (4 regular + 3 client site), Half Day = 3, Absent = 5, Rate = (7 + 1.5)/15 = 56.67%
        Employee emp = makeEmployee(101L, "emp@company.com", "Employee");
        LocalDate today = LocalDate.of(2026, 12, 21);
        AttendancePolicy policy = new AttendancePolicy();
        policy.setWeeklyOffPolicy("SAT_SUN");

        List<Attendance> rows = List.of(
                makeAtt(emp, LocalDate.of(2026, 12, 1), AttendanceStatus.PRESENT, 8.5, true),
                makeAtt(emp, LocalDate.of(2026, 12, 2), AttendanceStatus.PRESENT, 8.0, false),
                makeAtt(emp, LocalDate.of(2026, 12, 3), AttendanceStatus.PRESENT, 8.0, false),
                makeAtt(emp, LocalDate.of(2026, 12, 4), AttendanceStatus.PRESENT, 8.0, false),
                makeAtt(emp, LocalDate.of(2026, 12, 7), AttendanceStatus.ABSENT, 0.0, false),
                makeAtt(emp, LocalDate.of(2026, 12, 10), AttendanceStatus.HALF_DAY, 5.0, false),
                makeAtt(emp, LocalDate.of(2026, 12, 11), AttendanceStatus.HALF_DAY, 5.0, false),
                makeAtt(emp, LocalDate.of(2026, 12, 14), AttendanceStatus.HALF_DAY, 5.0, false),
                makeAtt(emp, LocalDate.of(2026, 12, 15), AttendanceStatus.ABSENT, 0.0, false),
                makeAtt(emp, LocalDate.of(2026, 12, 16), AttendanceStatus.ABSENT, 0.0, false),
                makeAtt(emp, LocalDate.of(2026, 12, 17), AttendanceStatus.ABSENT, 0.0, false),
                makeAtt(emp, LocalDate.of(2026, 12, 18), AttendanceStatus.ABSENT, 0.0, false),
                makeAtt(emp, LocalDate.of(2026, 12, 21), AttendanceStatus.ABSENT, 0.0, false)
        );

        when(employeeRepo.findByEmail("emp@company.com")).thenReturn(Optional.of(emp));
        when(policyService.findActiveOptional()).thenReturn(Optional.of(policy));
        when(attendanceRepo.findByEmployeeAndDateBetweenAndIsDeletedFalse(eq(emp), any(), any())).thenReturn(rows);
        when(calendarSupport.getApprovedLeaves(eq(emp), any(), any())).thenReturn(List.of());
        when(calendarSupport.indexApprovedLeavesByDate(any(), any(), any())).thenReturn(Map.of());
        when(calendarSupport.resolveHolidayDatesForEmployee(eq(emp), any(), any())).thenReturn(Set.of());
        when(calendarSupport.isWeeklyOff(any(), any(), any())).thenAnswer(inv -> {
            LocalDate d = inv.getArgument(0);
            return d.getDayOfWeek().getValue() >= 6;
        });
        when(calendarSupport.resolveApprovedClientSiteDates(eq(101L), any(), any())).thenReturn(Set.of(
                LocalDate.of(2026, 12, 7),
                LocalDate.of(2026, 12, 8),
                LocalDate.of(2026, 12, 9)
        ));

        AttendanceSummaryResponse res = makeSummaryUseCase(today).execute("emp@company.com", 12, 2026);

        assertEquals(15, res.getElapsedWorkingDays());
        assertEquals(7, res.getPresentDays());
        assertEquals(4, res.getRegularPresentDays());
        assertEquals(3, res.getClientSitePresentDays());
        assertEquals(3, res.getHalfDays());
        assertEquals(5, res.getAbsentDays());
        assertEquals(1, res.getLateArrivals());
        assertEquals(56.67, res.getAttendancePercentage(), 0.01);
    }

    @Test
    void summary_zeroElapsedDays_returnsZeroPercentageWithoutNaN() {
        Employee emp = makeEmployee(102L, "new@company.com", "Employee");
        emp.setJoiningDate(LocalDate.of(2026, 12, 28));
        when(employeeRepo.findByEmail("new@company.com")).thenReturn(Optional.of(emp));
        when(policyService.findActiveOptional()).thenReturn(Optional.empty());
        when(attendanceRepo.findByEmployeeAndDateBetweenAndIsDeletedFalse(eq(emp), any(), any())).thenReturn(List.of());
        when(calendarSupport.getApprovedLeaves(eq(emp), any(), any())).thenReturn(List.of());
        when(calendarSupport.indexApprovedLeavesByDate(any(), any(), any())).thenReturn(Map.of());
        when(calendarSupport.resolveHolidayDatesForEmployee(eq(emp), any(), any())).thenReturn(Set.of());
        when(calendarSupport.resolveApprovedClientSiteDates(eq(102L), any(), any())).thenReturn(Set.of());

        AttendanceSummaryResponse res = makeSummaryUseCase(LocalDate.of(2026, 12, 10)).execute("new@company.com", 12, 2026);

        assertEquals(0, res.getElapsedWorkingDays());
        assertEquals(0.0, res.getAttendancePercentage());
        assertEquals(0, res.getAbsentDays());
    }

    @Test
    void summary_clientSiteOnHoliday_stillCountsAsPresent() {
        Employee emp = makeEmployee(103L, "cs@company.com", "Employee");
        LocalDate holiday = LocalDate.of(2026, 12, 25);
        when(employeeRepo.findByEmail("cs@company.com")).thenReturn(Optional.of(emp));
        when(policyService.findActiveOptional()).thenReturn(Optional.empty());
        when(attendanceRepo.findByEmployeeAndDateBetweenAndIsDeletedFalse(eq(emp), any(), any())).thenReturn(List.of());
        when(calendarSupport.getApprovedLeaves(eq(emp), any(), any())).thenReturn(List.of());
        when(calendarSupport.indexApprovedLeavesByDate(any(), any(), any())).thenReturn(Map.of());
        when(calendarSupport.resolveHolidayDatesForEmployee(eq(emp), any(), any())).thenReturn(Set.of(holiday));
        when(calendarSupport.isWeeklyOff(any(), any(), any())).thenReturn(false);
        when(calendarSupport.resolveApprovedClientSiteDates(eq(103L), any(), any())).thenReturn(Set.of(holiday));

        AttendanceSummaryResponse res = makeSummaryUseCase(LocalDate.of(2026, 12, 25)).execute("cs@company.com", 12, 2026);

        assertEquals(1, res.getPresentDays());
        assertEquals(1, res.getClientSitePresentDays());
        assertEquals(0, res.getRegularPresentDays());
        assertEquals(1, res.getHolidays());
    }

    @Test
    void reviewClientSiteApproval_reconcilesHalfDayToPresent_andPreservesActualTimestamps() {
        Employee hr = makeEmployee(1L, "hr@company.com", "HR");
        Employee emp = makeEmployee(2L, "emp@company.com", "Employee");
        com.hrms.master.domain.Branch branch = new com.hrms.master.domain.Branch();
        branch.setId(1L);
        hr.setBranch(branch);
        emp.setBranch(branch);
        LocalDate workDate = LocalDate.of(2026, 12, 18);

        EmployeeVerificationRequest req = new EmployeeVerificationRequest();
        req.setId(50L);
        req.setEmployee(emp);
        req.setStatus(VerificationStatus.PENDING_VERIFICATION);
        req.setIsDeleted(false);
        req.setDatesJson("[\"2026-12-18\"]");

        Attendance halfDay = makeAtt(emp, workDate, AttendanceStatus.HALF_DAY, 4.5, true);
        LocalTime origCheckIn = halfDay.getCheckIn();

        when(employeeRepo.findByEmailAndIsDeletedFalse("hr@company.com")).thenReturn(Optional.of(hr));
        when(verificationRepo.findLockedById(50L)).thenReturn(Optional.of(req));
        when(calendarSupport.parseDatesJson("[\"2026-12-18\"]")).thenReturn(Set.of(workDate));
        when(calendarSupport.getApprovedLeaves(emp, workDate, workDate)).thenReturn(List.of());
        when(attendanceRepo.findByEmployeeAndDateForUpdate(emp, workDate)).thenReturn(Optional.of(halfDay));

        ReviewVerificationUseCase useCase = new ReviewVerificationUseCase(
                verificationRepo, employeeRepo, attendanceRepo, calendarSupport);
        VerificationReviewReq review = new VerificationReviewReq();
        review.setDecision("APPROVE");

        String result = useCase.execute(50L, "hr@company.com", review);

        assertEquals("APPROVED", result);
        ArgumentCaptor<Attendance> cap = ArgumentCaptor.forClass(Attendance.class);
        verify(attendanceRepo).save(cap.capture());
        assertEquals(AttendanceStatus.PRESENT, cap.getValue().getStatus());
        assertEquals(origCheckIn, cap.getValue().getCheckIn());
        assertTrue(Boolean.TRUE.equals(cap.getValue().getIsManualEntry()));
    }

    @Test
    void reviewClientSiteApproval_doesNotOverwriteApprovedFullDayLeave() {
        Employee hr = makeEmployee(1L, "hr@company.com", "HR");
        Employee emp = makeEmployee(2L, "emp@company.com", "Employee");
        com.hrms.master.domain.Branch branch = new com.hrms.master.domain.Branch();
        branch.setId(1L);
        hr.setBranch(branch);
        emp.setBranch(branch);
        LocalDate workDate = LocalDate.of(2026, 12, 18);

        EmployeeVerificationRequest req = new EmployeeVerificationRequest();
        req.setId(51L);
        req.setEmployee(emp);
        req.setStatus(VerificationStatus.PENDING_VERIFICATION);
        req.setIsDeleted(false);
        req.setDatesJson("[\"2026-12-18\"]");

        Leave approvedLeave = new Leave();
        approvedLeave.setStatus(LeaveStatus.APPROVED);
        approvedLeave.setIsHalfDay(false);

        when(employeeRepo.findByEmailAndIsDeletedFalse("hr@company.com")).thenReturn(Optional.of(hr));
        when(verificationRepo.findLockedById(51L)).thenReturn(Optional.of(req));
        when(calendarSupport.parseDatesJson("[\"2026-12-18\"]")).thenReturn(Set.of(workDate));
        when(calendarSupport.getApprovedLeaves(emp, workDate, workDate)).thenReturn(List.of(approvedLeave));
        when(calendarSupport.isHalfDayLeave(approvedLeave)).thenReturn(false);

        ReviewVerificationUseCase useCase = new ReviewVerificationUseCase(
                verificationRepo, employeeRepo, attendanceRepo, calendarSupport);
        VerificationReviewReq review = new VerificationReviewReq();
        review.setDecision("APPROVE");

        useCase.execute(51L, "hr@company.com", review);

        verify(attendanceRepo, never()).save(any(Attendance.class));
    }
}
