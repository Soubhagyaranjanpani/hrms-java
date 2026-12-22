package com.hrms.availability.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.hrms.availability.application.EmployeeAvailabilityService;
import com.hrms.availability.dto.CheckInEligibilityResponse;
import com.hrms.availability.dto.EmployeeAvailabilityResponse;
import com.hrms.common.dto.response.ApiResponse;
import com.hrms.common.utils.ResponseUtils;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequiredArgsConstructor
public class EmployeeAvailabilityController {

    private final EmployeeAvailabilityService availabilityService;
    private final EmployeeRepository employeeRepo;

    @GetMapping("/api/availability/employees/{employeeId}")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<EmployeeAvailabilityResponse> getEmployeeAvailability(
            @PathVariable Long employeeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return ResponseUtils.createSuccessResponse(
                availabilityService.getEmployeeWorkingCalendar(employeeId, startDate, endDate),
                new TypeReference<>() {}
        );
    }

    @GetMapping("/api/availability/team")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<List<EmployeeAvailabilityResponse>> getTeamAvailability(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            Principal principal) {
        if (principal == null || principal.getName() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        Employee viewer = employeeRepo.findByEmail(principal.getName())
                .filter(e -> !Boolean.TRUE.equals(e.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not found"));

        List<Employee> team = employeeRepo.findByManager_Id(viewer.getId()).stream()
                .filter(e -> !Boolean.TRUE.equals(e.getIsDeleted()) && Boolean.TRUE.equals(e.getIsActive()))
                .toList();

        List<EmployeeAvailabilityResponse> responses = team.stream()
                .map(e -> availabilityService.getEmployeeWorkingCalendar(e.getId(), startDate, endDate))
                .toList();

        return ResponseUtils.createSuccessResponse(responses, new TypeReference<>() {});
    }

    @GetMapping("/api/attendance/check-in-eligibility")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<CheckInEligibilityResponse> getCheckInEligibility(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            Principal principal) {
        if (principal == null || principal.getName() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        Employee emp = employeeRepo.findByEmail(principal.getName())
                .filter(e -> !Boolean.TRUE.equals(e.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found"));

        LocalDateTime dateTime = date != null ? date.atStartOfDay() : LocalDateTime.now();
        return ResponseUtils.createSuccessResponse(
                availabilityService.validateAttendanceCheckIn(emp.getId(), dateTime),
                new TypeReference<>() {}
        );
    }
}
