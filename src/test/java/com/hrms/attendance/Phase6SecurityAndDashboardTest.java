package com.hrms.attendance;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.EmployeeVerification.infrastructure.EmployeeVerificationRepository;
import com.hrms.attendance.api.AttendanceController;
import com.hrms.attendance.api.AttendanceExceptionHandler;
import com.hrms.attendance.api.AttendancePolicyController;
import com.hrms.attendance.api.ShiftController;
import com.hrms.attendance.application.*;
import com.hrms.attendance.domain.Attendance;
import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.attendance.domain.AttendanceStatus;
import com.hrms.attendance.dto.AttendanceLeaveDashboardResponse;
import com.hrms.attendance.dto.AttendanceSummaryResponse;
import com.hrms.attendance.dto.ShiftResponse;
import com.hrms.attendance.infrastructure.AttendancePolicyRepository;
import com.hrms.attendance.infrastructure.AttendanceRepository;
import com.hrms.common.dto.response.ApiResponse;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.infrastructure.HolidayRepository;
import com.hrms.leave.infrastructure.LeaveRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.security.Principal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringJUnitConfig(Phase6SecurityAndDashboardTest.TestConfig.class)
class Phase6SecurityAndDashboardTest {

    @Configuration
    @EnableMethodSecurity(prePostEnabled = true)
    static class TestConfig {
        @Bean
        CheckInUseCase checkInUseCase() {
            return mock(CheckInUseCase.class);
        }

        @Bean
        CheckOutUseCase checkOutUseCase() {
            return mock(CheckOutUseCase.class);
        }

        @Bean
        GetMyAttendanceUseCase getMyAttendanceUseCase() {
            return mock(GetMyAttendanceUseCase.class);
        }

        @Bean
        GetAttendanceSummaryUseCase getAttendanceSummaryUseCase() {
            return mock(GetAttendanceSummaryUseCase.class);
        }

        @Bean
        GetAttendanceLeaveDashboardUseCase getAttendanceLeaveDashboardUseCase() {
            return mock(GetAttendanceLeaveDashboardUseCase.class);
        }

        @Bean
        AttendancePolicyService attendancePolicyService() {
            return mock(AttendancePolicyService.class);
        }

        @Bean
        ShiftPolicyService shiftPolicyService() {
            return mock(ShiftPolicyService.class);
        }

        @Bean
        AttendanceController attendanceController(
                CheckInUseCase cIn,
                CheckOutUseCase cOut,
                GetMyAttendanceUseCase my,
                GetAttendanceSummaryUseCase sum,
                GetAttendanceLeaveDashboardUseCase dash) {
            return new AttendanceController(cIn, cOut, my, sum, dash);
        }

        @Bean
        AttendancePolicyController attendancePolicyController(AttendancePolicyService svc) {
            return new AttendancePolicyController(svc);
        }

        @Bean
        ShiftController shiftController(ShiftPolicyService svc) {
            return new ShiftController(svc);
        }
    }

    @Autowired
    private AttendanceController attendanceController;
    @Autowired
    private AttendancePolicyController policyController;
    @Autowired
    private ShiftController shiftController;
    @Autowired
    private CheckInUseCase checkInUseCase;
    @Autowired
    private CheckOutUseCase checkOutUseCase;
    @Autowired
    private GetMyAttendanceUseCase getMyAttendanceUseCase;
    @Autowired
    private GetAttendanceSummaryUseCase summaryUseCase;
    @Autowired
    private GetAttendanceLeaveDashboardUseCase dashboardUseCase;
    @Autowired
    private AttendancePolicyService policyService;
    @Autowired
    private ShiftPolicyService shiftPolicyService;

    @Test
    @WithMockUser(username = "emp@example.com", roles = {"EMPLOYEE"})
    void employee_cannotModifyPoliciesOrShifts_butCanUseSelfAttendanceAndReadEndpoints() {
        AttendancePolicy req = new AttendancePolicy();
        req.setName("Test");

        assertThrows(AccessDeniedException.class, () -> policyController.create(req));
        assertThrows(AccessDeniedException.class, () -> policyController.update(1L, req));
        assertThrows(AccessDeniedException.class, () -> policyController.activate(1L));
        assertThrows(AccessDeniedException.class, () -> policyController.delete(1L));

        assertThrows(AccessDeniedException.class, () -> shiftController.createShift(new com.hrms.attendance.domain.ShiftMaster()));
        assertThrows(AccessDeniedException.class, () -> shiftController.updateShift(1L, new com.hrms.attendance.domain.ShiftMaster()));
        assertThrows(AccessDeniedException.class, () -> shiftController.deleteShift(1L));
        assertThrows(AccessDeniedException.class, () -> shiftController.updateShiftSettings(new com.hrms.attendance.dto.ShiftPolicySettingsDTO()));

        when(policyService.getActive()).thenReturn(req);
        when(shiftPolicyService.getAllShifts()).thenReturn(List.of());
        when(checkInUseCase.execute("emp@example.com", "GS")).thenReturn(new ApiResponse<>("SUCCESS", "ok", null));

        assertEquals(200, policyController.getActive().getStatus());
        assertEquals(200, shiftController.getAllShifts().getStatus());
        Principal p = () -> "emp@example.com";
        assertEquals("SUCCESS", attendanceController.checkIn("GS", p).getStatuss());
    }

    @Test
    @WithMockUser(username = "mgr@example.com", roles = {"MANAGER"})
    void manager_cannotModifyPoliciesOrShifts() {
        assertThrows(AccessDeniedException.class, () -> policyController.activate(1L));
        assertThrows(AccessDeniedException.class, () -> shiftController.deleteShift(1L));
    }

    @Test
    @WithMockUser(username = "hr@example.com", roles = {"HR"})
    void hr_canViewButCannotModifyPoliciesOrShifts() {
        AttendancePolicy req = new AttendancePolicy();
        req.setId(5L);
        req.setName("HR Policy");
        when(policyService.getActive()).thenReturn(req);
        when(shiftPolicyService.getAllShifts()).thenReturn(List.of(ShiftResponse.builder().code("GS").build()));

        assertEquals(200, policyController.getActive().getStatus());
        assertEquals(200, shiftController.getAllShifts().getStatus());

        assertThrows(AccessDeniedException.class, () -> policyController.create(req));
        assertThrows(AccessDeniedException.class, () -> policyController.update(5L, req));
        assertThrows(AccessDeniedException.class, () -> policyController.activate(5L));
        assertThrows(AccessDeniedException.class, () -> policyController.delete(5L));
        assertThrows(AccessDeniedException.class, () -> shiftController.createShift(new com.hrms.attendance.domain.ShiftMaster()));
        assertThrows(AccessDeniedException.class, () -> shiftController.updateShift(1L, new com.hrms.attendance.domain.ShiftMaster()));
        assertThrows(AccessDeniedException.class, () -> shiftController.deleteShift(1L));
        assertThrows(AccessDeniedException.class, () -> shiftController.updateShiftSettings(new com.hrms.attendance.dto.ShiftPolicySettingsDTO()));
    }

    @Test
    @WithMockUser(username = "admin@example.com", roles = {"ADMIN"})
    void admin_canManagePoliciesAndShifts() {
        AttendancePolicy req = new AttendancePolicy();
        req.setId(5L);
        req.setName("Admin Policy");
        when(policyService.save(any())).thenReturn(req);
        when(policyService.update(eq(5L), any())).thenReturn(req);
        when(shiftPolicyService.saveShift(any())).thenReturn(ShiftResponse.builder().code("GS").build());

        assertEquals(200, policyController.create(req).getStatus());
        assertEquals(200, policyController.update(5L, req).getStatus());
        assertEquals(200, policyController.activate(5L).getStatus());
        assertEquals(200, policyController.delete(5L).getStatus());
        assertEquals(200, shiftController.createShift(new com.hrms.attendance.domain.ShiftMaster()).getStatus());
    }

    @Test
    @WithMockUser(username = "emp@example.com", roles = {"EMPLOYEE"})
    void apiContractsAndSanitizedExceptionHandler_preserveExistingEndpointsAndHideStackTraces() throws Exception {
        MockMvc mvc = MockMvcBuilders
                .standaloneSetup(attendanceController, policyController, shiftController)
                .setControllerAdvice(new AttendanceExceptionHandler())
                .build();

        Principal p = () -> "emp@example.com";

        when(checkInUseCase.execute("emp@example.com", "GS"))
                .thenReturn(new ApiResponse<>("SUCCESS", "Checked in", null));
        when(checkOutUseCase.execute("emp@example.com", "GS"))
                .thenReturn(new ApiResponse<>("SUCCESS", "Checked out", null));
        when(getMyAttendanceUseCase.execute("emp@example.com")).thenReturn(List.of());
        when(summaryUseCase.execute("emp@example.com", 12, 2026))
                .thenReturn(new AttendanceSummaryResponse());
        when(dashboardUseCase.execute("emp@example.com", 12, 2026))
                .thenReturn(List.of());

        mvc.perform(post("/api/attendance/check-in").param("shiftCode", "GS").principal(p))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statuss").value("SUCCESS"));

        mvc.perform(post("/api/attendance/check-out").param("shiftCode", "GS").principal(p))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statuss").value("SUCCESS"));

        mvc.perform(get("/api/attendance/my").principal(p))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200));

        mvc.perform(get("/api/attendance/summary").param("month", "12").param("year", "2026").principal(p))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200));

        mvc.perform(get("/api/attendance/dashboard").param("month", "12").param("year", "2026").principal(p))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200));

        // Null Principal rejected cleanly with 403
        mvc.perform(get("/api/attendance/my"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.statuss").value("FAILURE"));

        // Sanitized 404 / 409 / 500 without stack traces
        when(policyService.getById(999L)).thenThrow(new NoSuchElementException("Policy not found with id: 999"));
        mvc.perform(get("/api/policies/attendance/999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        when(checkInUseCase.execute("emp@example.com", "CONFLICT"))
                .thenThrow(new DataIntegrityViolationException("duplicate key value violates unique constraint"));
        mvc.perform(post("/api/attendance/check-in").param("shiftCode", "CONFLICT").principal(p))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Concurrent or duplicate attendance record conflict"));

        when(summaryUseCase.execute("emp@example.com", 1, 2026))
                .thenThrow(new RuntimeException("jdbc:postgresql://secret-host:5432/db"));
        mvc.perform(get("/api/attendance/summary").param("month", "1").param("year", "2026").principal(p))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("Unable to process attendance request"));
    }

    @Test
    void dashboardAndSummary_handleMultiDayLeaveSpanningMonthBoundaryAndPreJoiningDates() {
        AttendanceRepository attRepo = mock(AttendanceRepository.class);
        EmployeeRepository empRepo = mock(EmployeeRepository.class);
        AttendancePolicyRepository polRepo = mock(AttendancePolicyRepository.class);
        LeaveRepository leaveRepo = mock(LeaveRepository.class);
        HolidayRepository holRepo = mock(HolidayRepository.class);
        EmployeeVerificationRepository verRepo = mock(EmployeeVerificationRepository.class);

        AttendancePolicyService polSvc = new AttendancePolicyService(polRepo);
        AttendanceCalendarSupport cal = new AttendanceCalendarSupport(
                leaveRepo, holRepo, verRepo, new ObjectMapper());

        Employee emp = new Employee();
        emp.setId(5L);
        emp.setEmail("join@example.com");
        emp.setFirstName("Joiner");
        emp.setIsActive(true);
        emp.setIsDeleted(false);
        emp.setJoiningDate(LocalDate.of(2026, 12, 5));

        AttendancePolicy pol = new AttendancePolicy();
        pol.setWeeklyOffPolicy("SAT_SUN");
        pol.setIsActive(true);

        // Multi-day leave Nov 29 - Dec 4 (before joining / spans month boundary, Dec 1-4)
        Leave multiDay = new Leave();
        multiDay.setEmployee(emp);
        multiDay.setStatus(LeaveStatus.APPROVED);
        multiDay.setIsDeleted(false);
        multiDay.setStartDate(LocalDate.of(2026, 11, 29));
        multiDay.setEndDate(LocalDate.of(2026, 12, 8)); // Dec 7 Mon, Dec 8 Tue after joining

        Attendance dec9 = new Attendance();
        dec9.setDate(LocalDate.of(2026, 12, 9));
        dec9.setCheckIn(LocalTime.of(9, 0));
        dec9.setCheckOut(LocalTime.of(18, 0));
        dec9.setWorkingHours(8.0);
        dec9.setStatus(AttendanceStatus.PRESENT);

        when(empRepo.findByEmail("join@example.com")).thenReturn(Optional.of(emp));
        when(polRepo.findFirstByIsActiveTrueOrderByIdDesc()).thenReturn(Optional.of(pol));
        when(attRepo.findByEmployeeAndDateBetweenAndIsDeletedFalse(eq(emp), any(), any()))
                .thenReturn(List.of(dec9));
        when(leaveRepo.findByEmployeeAndStartDateLessThanEqualAndEndDateGreaterThanEqual(eq(emp), any(), any()))
                .thenReturn(List.of(multiDay));
        when(holRepo.findByDateBetween(any(), any())).thenReturn(List.of());
        when(verRepo.findByEmployee_IdAndIsDeletedFalseOrderByCreatedAtDesc(5L)).thenReturn(List.of());

        GetAttendanceLeaveDashboardUseCase dashUc = new GetAttendanceLeaveDashboardUseCase(
                attRepo, empRepo, polSvc, cal) {
            @Override
            protected LocalDate currentDate() {
                return LocalDate.of(2026, 12, 10);
            }
        };

        List<AttendanceLeaveDashboardResponse> dash = dashUc.execute("join@example.com", 12, 2026);
        assertEquals(31, dash.size());
        assertEquals("PRESENT", dash.get(8).getStatus()); // Dec 9

        GetAttendanceSummaryUseCase sumUc = new GetAttendanceSummaryUseCase(
                attRepo, empRepo, polSvc, cal) {
            @Override
            protected LocalDate currentDate() {
                return LocalDate.of(2026, 12, 10);
            }
        };
        AttendanceSummaryResponse sum = sumUc.execute("join@example.com", 12, 2026);
        // Joining Dec 5 (Sat), Dec 6 (Sun) = weekly offs; Dec 7 & 8 = 2 working leave days; Dec 9 = 1 present
        assertEquals(1, sum.getPresentDays());
        assertEquals(2, sum.getLeaveDays());
        assertEquals(8.0, sum.getTotalWorkingHours());
    }
}
