package com.hrms.attendance.application;

import com.hrms.attendance.domain.Attendance;
import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.attendance.engine.AttendancePolicyEngine;
import com.hrms.attendance.infrastructure.AttendanceRepository;
import com.hrms.common.dto.response.ApiResponse;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
@Slf4j
public class CheckOutUseCase {

    private final AttendanceRepository attendanceRepo;
    private final EmployeeRepository employeeRepo;
    private final AttendancePolicyService policyService;
    private final ShiftPolicyService shiftPolicyService;
    private final AttendancePolicyEngine policyEngine;

    @Transactional
    public ApiResponse<String> execute(String email) {
        return execute(email, null);
    }

    @Transactional
    public ApiResponse<String> execute(String email, String shiftCode) {
        if (email == null || email.isBlank()) {
            return new ApiResponse<>("FAILURE", "Authenticated employee email is required", null);
        }

        Employee employee = employeeRepo.findByEmail(email).orElse(null);
        if (employee == null || Boolean.TRUE.equals(employee.getIsDeleted())) {
            return new ApiResponse<>("FAILURE", "Employee not found", null);
        }
        if (!Boolean.TRUE.equals(employee.getIsActive()) || Boolean.TRUE.equals(employee.getIsRetirement())) {
            return new ApiResponse<>("FAILURE", "Employee account is inactive", null);
        }

        if (employee.getId() != null) {
            attendanceRepo.lockEmployeeById(employee.getId());
        }

        LocalDateTime nowDt = currentDateTime();
        LocalDate today = nowDt.toLocalDate();

        Attendance attendance = attendanceRepo
                .findByEmployeeAndDateForUpdate(employee, today)
                .filter(a -> !Boolean.TRUE.equals(a.getIsDeleted()))
                .orElse(null);

        if (attendance == null || attendance.getCheckIn() == null) {
            Attendance yesterdayOpen = attendanceRepo
                    .findByEmployeeAndDateForUpdate(employee, today.minusDays(1))
                    .filter(a -> !Boolean.TRUE.equals(a.getIsDeleted()))
                    .filter(a -> a.getCheckIn() != null && a.getCheckOut() == null)
                    .orElse(null);
            if (yesterdayOpen != null) {
                attendance = yesterdayOpen;
            }
        }

        if (attendance == null) {
            return new ApiResponse<>("FAILURE", "Check-in not found", null);
        }

        if (attendance.getCheckIn() == null) {
            return new ApiResponse<>("FAILURE", "Check-in missing", null);
        }

        if (attendance.getCheckOut() != null) {
            return new ApiResponse<>("FAILURE", "Already checked out", null);
        }

        AttendancePolicy activePolicy = policyService.findActiveOptional().orElse(null);
        if (activePolicy == null) {
            return new ApiResponse<>("FAILURE", "Attendance policy not configured", null);
        }
        if (activePolicy.getHalfDayThresholdHours() == null || activePolicy.getFullDayHours() == null) {
            return new ApiResponse<>("FAILURE", "Active attendance policy thresholds are not configured", null);
        }

        ShiftPolicyService.ResolvedShift shift;
        try {
            shift = shiftPolicyService.resolveEffectiveShift(shiftCode, activePolicy);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            return new ApiResponse<>("FAILURE", ex.getMessage(), null);
        }

        AttendancePolicyEngine.EffectiveRules rules = policyEngine.resolveEffectiveRules(activePolicy, shift);
        if (attendance.getDate().isBefore(today) && !rules.nightShift()) {
            rules = new AttendancePolicyEngine.EffectiveRules(
                    rules.shiftCode(),
                    rules.shiftName(),
                    rules.shiftStart(),
                    rules.shiftEnd(),
                    rules.shiftDurationHours(),
                    rules.halfDayThresholdHours(),
                    rules.fullDayHours(),
                    rules.graceMinutes(),
                    rules.breakMinutes(),
                    rules.checkInBeforeMinutes(),
                    rules.checkInCloseMinutes(),
                    rules.enforceCheckOutAfterShift(),
                    rules.checkOutGraceMinutes(),
                    rules.allowOvertime(),
                    true
            );
        }

        AttendancePolicyEngine.PunchWindowDecision decision = policyEngine.validateCheckOutWindow(
                nowDt, attendance.getDate(), attendance.getCheckIn(), rules);
        if (!decision.allowed()) {
            return new ApiResponse<>("FAILURE", decision.message(), null);
        }

        attendance.setCheckOut(nowDt.toLocalTime());
        policyEngine.applyCheckOut(attendance, rules, nowDt);
        attendance.setUpdatedBy(email);

        attendanceRepo.save(attendance);

        log.info("Employee {} checked out at {} (Status={}, Hours={}, Shift={})",
                email, attendance.getCheckOut(), attendance.getStatus(),
                attendance.getWorkingHours(), rules.shiftCode());

        return new ApiResponse<>("SUCCESS", "Checked out successfully", null);
    }

    protected LocalDateTime currentDateTime() {
        return LocalDateTime.now();
    }
}