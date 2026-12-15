package com.hrms.attendance.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.hrms.attendance.application.*;
import com.hrms.attendance.dto.*;
import com.hrms.common.dto.response.ApiResponse;
import com.hrms.common.utils.ResponseUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/attendance")
public class AttendanceController {

    private final CheckInUseCase checkInUseCase;
    private final CheckOutUseCase checkOutUseCase;
    private final GetMyAttendanceUseCase getMyAttendanceUseCase;
    private final GetAttendanceSummaryUseCase summaryUseCase;
    private final GetAttendanceLeaveDashboardUseCase dashboardUseCase;
    private final GetAllEmployeeAttendanceUseCase getAllEmployeeAttendanceUseCase;

    public AttendanceController(
            CheckInUseCase checkInUseCase,
            CheckOutUseCase checkOutUseCase,
            GetMyAttendanceUseCase getMyAttendanceUseCase,
            GetAttendanceSummaryUseCase summaryUseCase,
            GetAttendanceLeaveDashboardUseCase dashboardUseCase) {
        this(checkInUseCase, checkOutUseCase, getMyAttendanceUseCase, summaryUseCase, dashboardUseCase, null);
    }

    @Autowired
    public AttendanceController(
            CheckInUseCase checkInUseCase,
            CheckOutUseCase checkOutUseCase,
            GetMyAttendanceUseCase getMyAttendanceUseCase,
            GetAttendanceSummaryUseCase summaryUseCase,
            GetAttendanceLeaveDashboardUseCase dashboardUseCase,
            GetAllEmployeeAttendanceUseCase getAllEmployeeAttendanceUseCase) {
        this.checkInUseCase = checkInUseCase;
        this.checkOutUseCase = checkOutUseCase;
        this.getMyAttendanceUseCase = getMyAttendanceUseCase;
        this.summaryUseCase = summaryUseCase;
        this.dashboardUseCase = dashboardUseCase;
        this.getAllEmployeeAttendanceUseCase = getAllEmployeeAttendanceUseCase;
    }

    @PostMapping("/check-in")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<String> checkIn(
            @RequestParam(required = false) String shiftCode,
            Principal p) {
        return checkInUseCase.execute(requireEmail(p), shiftCode);
    }

    @PostMapping("/check-out")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<String> checkOut(
            @RequestParam(required = false) String shiftCode,
            Principal p) {
        return checkOutUseCase.execute(requireEmail(p), shiftCode);
    }

    @GetMapping("/my")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<List<AttendanceResponse>> my(Principal p) {
        return ResponseUtils.createSuccessResponse(
                getMyAttendanceUseCase.execute(requireEmail(p)),
                new TypeReference<>() {}
        );
    }

    @GetMapping("/summary")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<AttendanceSummaryResponse> summary(
            @RequestParam int month,
            @RequestParam int year,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                summaryUseCase.execute(requireEmail(p), month, year),
                new TypeReference<>() {}
        );
    }

    @GetMapping("/dashboard")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<List<AttendanceLeaveDashboardResponse>> dashboard(
            @RequestParam int month,
            @RequestParam int year,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                dashboardUseCase.execute(requireEmail(p), month, year),
                new TypeReference<>() {}
        );
    }

    @GetMapping("/all")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<List<AllEmployeeAttendanceResponse>> allEmployeeAttendance(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) Long branchId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                getAllEmployeeAttendanceUseCase.execute(requireEmail(p), date, startDate, endDate, departmentId, branchId, status, search),
                new TypeReference<>() {}
        );
    }

    private String requireEmail(Principal principal) {
        if (principal == null || principal.getName() == null || principal.getName().isBlank()) {
            throw new AccessDeniedException("Authentication is required");
        }
        return principal.getName();
    }
}