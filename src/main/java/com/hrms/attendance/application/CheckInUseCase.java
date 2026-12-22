package com.hrms.attendance.application;

import com.hrms.attendance.domain.Attendance;
import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.attendance.domain.AttendanceStatus;
import com.hrms.attendance.engine.AttendancePolicyEngine;
import com.hrms.attendance.infrastructure.AttendanceRepository;
import com.hrms.common.dto.response.ApiResponse;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.Leave;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class CheckInUseCase {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private final AttendanceRepository attendanceRepo;
    private final EmployeeRepository empRepo;
    private final AttendancePolicyService policyService;
    private final ShiftPolicyService shiftPolicyService;
    private final AttendancePolicyEngine policyEngine;
    private final AttendanceCalendarSupport calendarSupport;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.hrms.availability.application.EmployeeAvailabilityService availabilityService;

    public ApiResponse<String> execute(String email) {
        return execute(email, null);
    }

    @Transactional
    public ApiResponse<String> execute(String email, String shiftCode) {
        if (email == null || email.isBlank()) {
            return new ApiResponse<>("FAILURE", "Authenticated employee email is required", null);
        }

        Employee emp = empRepo.findByEmail(email).orElse(null);
        if (emp == null || Boolean.TRUE.equals(emp.getIsDeleted())) {
            return new ApiResponse<>("FAILURE", "Employee not found", null);
        }
        if (!Boolean.TRUE.equals(emp.getIsActive()) || Boolean.TRUE.equals(emp.getIsRetirement())) {
            return new ApiResponse<>("FAILURE", "Employee account is inactive", null);
        }

        if (emp.getId() != null) {
            attendanceRepo.lockEmployeeById(emp.getId());
        }

        AttendancePolicy activePolicy = policyService.findActiveOptional().orElse(null);
        if (activePolicy == null) {
            return new ApiResponse<>("FAILURE", "Attendance policy not configured", null);
        }
        ShiftPolicyService.ResolvedShift shift;
        try {
            shift = shiftPolicyService.resolveEffectiveShift(shiftCode, activePolicy);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            return new ApiResponse<>("FAILURE", ex.getMessage(), null);
        }

        AttendancePolicyEngine.EffectiveRules rules = policyEngine.resolveEffectiveRules(activePolicy, shift);
        LocalDateTime nowDt = currentDateTime();
        AttendancePolicyEngine.PunchWindowDecision window = policyEngine.validateCheckInWindow(nowDt, rules);
        LocalDate attendanceDate = window.attendanceDate();

        if (emp.getJoiningDate() != null && attendanceDate.isBefore(emp.getJoiningDate())) {
            return new ApiResponse<>("FAILURE", "Check-in is not permitted before your joining date", null);
        }
        if (calendarSupport.isHolidayForEmployee(emp, attendanceDate)) {
            return new ApiResponse<>("FAILURE", "Today is a holiday; check-in is not required", null);
        }
        if (calendarSupport.isWeeklyOff(attendanceDate, activePolicy, emp)) {
            return new ApiResponse<>("FAILURE", "Today is a weekly off; check-in is not permitted", null);
        }

        List<Leave> approvedLeaves = calendarSupport.getApprovedLeaves(emp, attendanceDate, attendanceDate);
        Optional<Leave> approvedLeaveOpt = calendarSupport.findApprovedLeaveForDate(approvedLeaves, attendanceDate);
        boolean halfDayLeave = false;
        if (approvedLeaveOpt.isPresent()) {
            if (!calendarSupport.isHalfDayLeave(approvedLeaveOpt.get())) {
                String msg = "You are on approved leave today. Attendance check-in is unavailable.";
                if (availabilityService != null && emp.getId() != null) {
                    try {
                        LocalDate nextWorking = availabilityService.getNextAvailableWorkingDate(emp.getId(), attendanceDate);
                        if (nextWorking != null) {
                            msg = "You are on approved leave today. Attendance check-in is unavailable. Your next working date is " + nextWorking + ".";
                        }
                    } catch (Exception ignored) {
                        // Keep default approved leave message
                    }
                }
                return new ApiResponse<>("FAILURE", msg, null);
            }
            halfDayLeave = true;
        }

        if (!window.allowed()) {
            return new ApiResponse<>("FAILURE", window.message(), null);
        }

        LocalTime now = nowDt.toLocalTime();
        Attendance attendance = attendanceRepo
                .findByEmployeeAndDateForUpdate(emp, attendanceDate)
                .orElse(null);

        if (attendance != null && !Boolean.TRUE.equals(attendance.getIsDeleted())) {
            if (attendance.getCheckOut() != null) {
                return new ApiResponse<>("FAILURE", "Already checked out for today; second check-in is not allowed", null);
            }
            if (attendance.getCheckIn() != null) {
                return new ApiResponse<>("FAILURE", "Already checked in today", null);
            }
            if (attendance.getStatus() == AttendanceStatus.HOLIDAY) {
                return new ApiResponse<>("FAILURE", "Today is a holiday; check-in is not required", null);
            }
            if (attendance.getStatus() == AttendanceStatus.LEAVE && !halfDayLeave) {
                return new ApiResponse<>("FAILURE", "You are on approved leave today", null);
            }

            attendance.setCheckIn(now);
            attendance.setUpdatedBy(email);
            policyEngine.applyCheckIn(attendance, rules);
            if (halfDayLeave) {
                attendance.setStatus(AttendanceStatus.HALF_DAY);
            }
            attendanceRepo.save(attendance);

            return new ApiResponse<>(
                    "SUCCESS",
                    "Checked in successfully at " + now.format(HH_MM) + " for " + rules.shiftName(),
                    null
            );
        }

        Attendance att = attendance != null ? attendance : new Attendance();
        att.setEmployee(emp);
        att.setDate(attendanceDate);
        att.setCheckIn(now);
        att.setIsDeleted(false);
        if (att.getId() == null) {
            att.setCreatedBy(email);
        } else {
            att.setUpdatedBy(email);
        }

        policyEngine.applyCheckIn(att, rules);
        if (halfDayLeave) {
            att.setStatus(AttendanceStatus.HALF_DAY);
        }

        try {
            attendanceRepo.saveAndFlush(att);
        } catch (DataIntegrityViolationException ex) {
            log.warn("Duplicate check-in prevented for employee {}", email);
            return new ApiResponse<>("FAILURE", "Already checked in today", null);
        }

        return new ApiResponse<>(
                "SUCCESS",
                "Checked in successfully at " + now.format(HH_MM) + " for " + rules.shiftName(),
                null
        );
    }

    protected LocalDateTime currentDateTime() {
        return LocalDateTime.now();
    }
}