package com.hrms.availability.application;

import com.hrms.attendance.application.AttendanceCalendarSupport;
import com.hrms.attendance.application.AttendancePolicyService;
import com.hrms.attendance.application.ShiftPolicyService;
import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.availability.dto.CheckInEligibilityResponse;
import com.hrms.availability.dto.EmployeeAvailabilityResponse;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.Holiday;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.infrastructure.LeaveRepository;
import com.hrms.task.application.TaskDeadlineCalculationService;
import com.hrms.task.dto.LeaveOverlapCheckResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Centralized single source of truth for employee availability across
 * Attendance, Leave, and Task modules.
 */
@Service
@RequiredArgsConstructor
public class EmployeeAvailabilityService {

    private static final int MAX_NEXT_WORKING_SEARCH_DAYS = 180;
    private static final double DEFAULT_SHIFT_HOURS = 8.0;

    private final EmployeeRepository employeeRepo;
    private final LeaveRepository leaveRepo;
    private final AttendancePolicyService policyService;
    private final ShiftPolicyService shiftPolicyService;
    private final AttendanceCalendarSupport calendarSupport;

    @Autowired(required = false)
    private TaskDeadlineCalculationService taskDeadlineCalculationService;

    @Transactional(readOnly = true)
    public EmployeeAvailabilityResponse getEmployeeAvailability(Long employeeId, LocalDate date) {
        LocalDate target = date != null ? date : LocalDate.now();
        return getEmployeeWorkingCalendar(employeeId, target, target);
    }

    @Transactional(readOnly = true)
    public boolean isEmployeeOnApprovedLeave(Long employeeId, LocalDate date) {
        if (employeeId == null || date == null) {
            return false;
        }
        Employee emp = findActiveEmployee(employeeId);
        List<Leave> leaves = calendarSupport.getApprovedLeaves(emp, date, date);
        return calendarSupport.findApprovedLeaveForDate(leaves, date).isPresent();
    }

    @Transactional(readOnly = true)
    public List<Leave> getApprovedLeaveOverlaps(Long employeeId, LocalDate startDate, LocalDate endDate) {
        if (employeeId == null || startDate == null || endDate == null || endDate.isBefore(startDate)) {
            return List.of();
        }
        Employee emp = findActiveEmployee(employeeId);
        return calendarSupport.getApprovedLeaves(emp, startDate, endDate);
    }

    @Transactional(readOnly = true)
    public double getAvailableWorkingHours(Long employeeId, LocalDate date) {
        EmployeeAvailabilityResponse res = getEmployeeAvailability(employeeId, date);
        return res.getAvailableWorkingHours();
    }

    @Transactional(readOnly = true)
    public EmployeeAvailabilityResponse getEmployeeWorkingCalendar(
            Long employeeId, LocalDate startDate, LocalDate endDate) {
        Employee emp = findActiveEmployee(employeeId);
        LocalDate start = startDate != null ? startDate : LocalDate.now();
        LocalDate end = endDate != null ? endDate : start;
        if (end.isBefore(start)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "endDate cannot be before startDate");
        }

        AttendancePolicy policy = policyService.findActiveOptional().orElse(null);
        double dailyShiftHours = resolveDailyShiftHours(policy);
        String shiftName = resolveShiftName(policy);

        List<Holiday> holidays = calendarSupport.fetchActiveHolidays(start, end);
        List<Leave> allOverlapping = leaveRepo.findByEmployeeAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
                emp, end, start);
        if (allOverlapping == null) {
            allOverlapping = List.of();
        }

        List<Leave> approvedLeaves = allOverlapping.stream()
                .filter(l -> l != null && !Boolean.TRUE.equals(l.getIsDeleted()) && l.getStatus() == LeaveStatus.APPROVED)
                .toList();
        List<Leave> pendingLeaves = allOverlapping.stream()
                .filter(l -> l != null && !Boolean.TRUE.equals(l.getIsDeleted())
                        && (l.getStatus() == LeaveStatus.PENDING || l.getStatus() == LeaveStatus.PENDING_L2))
                .toList();

        List<EmployeeAvailabilityResponse.DayAvailability> days = new ArrayList<>();
        double totalAvailableHours = 0.0;

        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            boolean beforeJoining = emp.getJoiningDate() != null && d.isBefore(emp.getJoiningDate());
            boolean inactive = !Boolean.TRUE.equals(emp.getIsActive()) || Boolean.TRUE.equals(emp.getIsRetirement());
            boolean weeklyOff = calendarSupport.isWeeklyOff(d, policy, emp);
            boolean holiday = calendarSupport.isHolidayForEmployee(emp, d, holidays);
            Optional<Leave> approvedOpt = calendarSupport.findApprovedLeaveForDate(approvedLeaves, d);
            Optional<Leave> pendingOpt = findLeaveForDate(pendingLeaves, d);

            boolean onApprovedLeave = approvedOpt.isPresent();
            boolean halfDayLeave = onApprovedLeave && calendarSupport.isHalfDayLeave(approvedOpt.get());
            String halfDaySession = halfDayLeave && approvedOpt.get().getHalfDaySession() != null
                    ? approvedOpt.get().getHalfDaySession().name()
                    : null;
            boolean pendingLeave = !onApprovedLeave && pendingOpt.isPresent();

            String status;
            boolean available;
            double dayHours;

            if (inactive) {
                status = "INACTIVE";
                available = false;
                dayHours = 0.0;
            } else if (beforeJoining) {
                status = "BEFORE_JOINING";
                available = false;
                dayHours = 0.0;
            } else if (holiday) {
                status = "HOLIDAY";
                available = false;
                dayHours = 0.0;
            } else if (weeklyOff) {
                status = "WEEKLY_OFF";
                available = false;
                dayHours = 0.0;
            } else if (onApprovedLeave && !halfDayLeave) {
                status = "ON_LEAVE";
                available = false;
                dayHours = 0.0;
            } else if (halfDayLeave) {
                status = "HALF_DAY_LEAVE";
                available = true;
                dayHours = round2(dailyShiftHours / 2.0);
            } else if (pendingLeave) {
                status = "PENDING_LEAVE";
                available = true;
                dayHours = dailyShiftHours;
            } else {
                status = "AVAILABLE";
                available = true;
                dayHours = dailyShiftHours;
            }

            totalAvailableHours += dayHours;
            days.add(EmployeeAvailabilityResponse.DayAvailability.builder()
                    .date(d)
                    .status(status)
                    .available(available)
                    .onApprovedLeave(onApprovedLeave)
                    .halfDayLeave(halfDayLeave)
                    .halfDaySession(halfDaySession)
                    .pendingLeave(pendingLeave)
                    .holiday(holiday)
                    .weeklyOff(weeklyOff)
                    .availableWorkingHours(dayHours)
                    .build());
        }

        EmployeeAvailabilityResponse.DayAvailability first = days.get(0);
        LocalDate nextWorking = first.isAvailable() && !first.isOnApprovedLeave()
                ? first.getDate()
                : getNextAvailableWorkingDate(employeeId, end);

        return EmployeeAvailabilityResponse.builder()
                .employeeId(emp.getId())
                .employeeName(emp.getFullName())
                .startDate(start)
                .endDate(end)
                .available(days.stream().allMatch(EmployeeAvailabilityResponse.DayAvailability::isAvailable))
                .status(first.getStatus())
                .onApprovedLeave(days.stream().anyMatch(EmployeeAvailabilityResponse.DayAvailability::isOnApprovedLeave))
                .halfDayLeave(days.stream().anyMatch(EmployeeAvailabilityResponse.DayAvailability::isHalfDayLeave))
                .halfDaySession(first.getHalfDaySession())
                .pendingLeave(days.stream().anyMatch(EmployeeAvailabilityResponse.DayAvailability::isPendingLeave))
                .holiday(first.isHoliday())
                .weeklyOff(first.isWeeklyOff())
                .availableWorkingHours(round2(totalAvailableHours))
                .dailyShiftHours(dailyShiftHours)
                .shiftName(shiftName)
                .nextWorkingDate(nextWorking)
                .calendar(days)
                .build();
    }

    @Transactional(readOnly = true)
    public CheckInEligibilityResponse validateAttendanceCheckIn(Long employeeId, LocalDateTime dateTime) {
        LocalDate date = dateTime != null ? dateTime.toLocalDate() : LocalDate.now();
        EmployeeAvailabilityResponse avail = getEmployeeAvailability(employeeId, date);

        if ("INACTIVE".equals(avail.getStatus())) {
            return CheckInEligibilityResponse.builder()
                    .eligible(false)
                    .errorCode("INACTIVE_EMPLOYEE")
                    .status(avail.getStatus())
                    .message("Employee account is inactive.")
                    .date(date)
                    .availableWorkingHours(0.0)
                    .build();
        }
        if ("BEFORE_JOINING".equals(avail.getStatus())) {
            return CheckInEligibilityResponse.builder()
                    .eligible(false)
                    .errorCode("BEFORE_JOINING")
                    .status(avail.getStatus())
                    .message("Check-in is not permitted before your joining date.")
                    .date(date)
                    .nextWorkingDate(avail.getNextWorkingDate())
                    .availableWorkingHours(0.0)
                    .build();
        }
        if (avail.isHoliday()) {
            return CheckInEligibilityResponse.builder()
                    .eligible(false)
                    .errorCode("HOLIDAY")
                    .status("HOLIDAY")
                    .message("Today is a holiday; check-in is not required.")
                    .date(date)
                    .nextWorkingDate(avail.getNextWorkingDate())
                    .availableWorkingHours(0.0)
                    .build();
        }
        if (avail.isWeeklyOff()) {
            return CheckInEligibilityResponse.builder()
                    .eligible(false)
                    .errorCode("WEEKLY_OFF")
                    .status("WEEKLY_OFF")
                    .message("Today is a weekly off; check-in is not permitted.")
                    .date(date)
                    .nextWorkingDate(avail.getNextWorkingDate())
                    .availableWorkingHours(0.0)
                    .build();
        }
        if (avail.isOnApprovedLeave() && !avail.isHalfDayLeave()) {
            LocalDate next = avail.getNextWorkingDate();
            String msg = next != null
                    ? "You are on approved leave today. Attendance check-in is unavailable. Your next working date is " + next + "."
                    : "You are on approved leave today. Attendance check-in is unavailable.";
            return CheckInEligibilityResponse.builder()
                    .eligible(false)
                    .errorCode("EMPLOYEE_ON_APPROVED_LEAVE")
                    .status("ON_LEAVE")
                    .message(msg)
                    .date(date)
                    .nextWorkingDate(next)
                    .availableWorkingHours(0.0)
                    .build();
        }
        if (avail.isHalfDayLeave()) {
            return CheckInEligibilityResponse.builder()
                    .eligible(true)
                    .status("HALF_DAY_LEAVE")
                    .message("Approved half-day leave detected. Check-in is permitted for your available working session.")
                    .date(date)
                    .halfDayLeave(true)
                    .halfDaySession(avail.getHalfDaySession())
                    .availableWorkingHours(avail.getAvailableWorkingHours())
                    .build();
        }
        return CheckInEligibilityResponse.builder()
                .eligible(true)
                .status(avail.isPendingLeave() ? "PENDING_LEAVE" : "AVAILABLE")
                .message(avail.isPendingLeave()
                        ? "You have a pending leave request for today. Normal check-in is allowed."
                        : "Eligible for check-in.")
                .date(date)
                .pendingLeaveWarning(avail.isPendingLeave())
                .availableWorkingHours(avail.getAvailableWorkingHours())
                .build();
    }

    @Transactional(readOnly = true)
    public LocalDate getNextAvailableWorkingDate(Long employeeId, LocalDate fromDate) {
        Employee emp = findActiveEmployee(employeeId);
        AttendancePolicy policy = policyService.findActiveOptional().orElse(null);
        LocalDate start = (fromDate != null ? fromDate : LocalDate.now()).plusDays(1);
        LocalDate horizon = start.plusDays(MAX_NEXT_WORKING_SEARCH_DAYS);

        List<Holiday> holidays = calendarSupport.fetchActiveHolidays(start, horizon);
        List<Leave> leaves = calendarSupport.getApprovedLeaves(emp, start, horizon);

        for (LocalDate d = start; !d.isAfter(horizon); d = d.plusDays(1)) {
            if (emp.getJoiningDate() != null && d.isBefore(emp.getJoiningDate())) {
                continue;
            }
            if (calendarSupport.isWeeklyOff(d, policy, emp)) {
                continue;
            }
            if (calendarSupport.isHolidayForEmployee(emp, d, holidays)) {
                continue;
            }
            Optional<Leave> leaveOpt = calendarSupport.findApprovedLeaveForDate(leaves, d);
            if (leaveOpt.isPresent() && !calendarSupport.isHalfDayLeave(leaveOpt.get())) {
                continue;
            }
            return d;
        }
        return null;
    }

    @Transactional(readOnly = true)
    public LeaveOverlapCheckResponse validateTaskAssignment(Long employeeId, LocalDate startDate, LocalDate endDate) {
        if (taskDeadlineCalculationService == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Task deadline service unavailable");
        }
        return taskDeadlineCalculationService.checkEmployeeLeaveOverlap(employeeId, startDate, endDate, null);
    }

    @Transactional(readOnly = true)
    public LocalDate calculateTaskDeadline(Long employeeId, LocalDate startDate, int workingDaysDuration) {
        if (workingDaysDuration <= 0) {
            return startDate != null ? startDate : LocalDate.now();
        }
        Employee emp = findActiveEmployee(employeeId);
        AttendancePolicy policy = policyService.findActiveOptional().orElse(null);
        LocalDate start = startDate != null ? startDate : LocalDate.now();
        LocalDate horizon = start.plusDays(Math.max(180, workingDaysDuration * 5));

        List<Holiday> holidays = calendarSupport.fetchActiveHolidays(start, horizon);
        List<Leave> leaves = calendarSupport.getApprovedLeaves(emp, start, horizon);

        double remainingUnits = workingDaysDuration;
        for (LocalDate d = start; !d.isAfter(horizon); d = d.plusDays(1)) {
            if (calendarSupport.isWeeklyOff(d, policy, emp) || calendarSupport.isHolidayForEmployee(emp, d, holidays)) {
                continue;
            }
            Optional<Leave> leaveOpt = calendarSupport.findApprovedLeaveForDate(leaves, d);
            if (leaveOpt.isPresent()) {
                if (calendarSupport.isHalfDayLeave(leaveOpt.get())) {
                    remainingUnits -= 0.5;
                }
            } else {
                remainingUnits -= 1.0;
            }
            if (remainingUnits <= 0.0001) {
                return d;
            }
        }
        return horizon;
    }

    public void recalculateAffectedTasks(Leave approvedLeave) {
        if (taskDeadlineCalculationService != null && approvedLeave != null) {
            taskDeadlineCalculationService.handleLeaveApprovedEvent(approvedLeave);
        }
    }

    private Employee findActiveEmployee(Long employeeId) {
        return employeeRepo.findById(employeeId)
                .filter(e -> !Boolean.TRUE.equals(e.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found: " + employeeId));
    }

    private Optional<Leave> findLeaveForDate(List<Leave> leaves, LocalDate date) {
        if (leaves == null || date == null) {
            return Optional.empty();
        }
        return leaves.stream()
                .filter(l -> l != null && l.getStartDate() != null && l.getEndDate() != null)
                .filter(l -> !date.isBefore(l.getStartDate()) && !date.isAfter(l.getEndDate()))
                .findFirst();
    }

    private double resolveDailyShiftHours(AttendancePolicy policy) {
        if (shiftPolicyService != null) {
            try {
                ShiftPolicyService.ResolvedShift shift = shiftPolicyService.resolveEffectiveShift(null, policy);
                if (shift != null && shift.durationHours() > 0) {
                    return round2(shift.durationHours());
                }
            } catch (Exception ignored) {
                // fallback
            }
        }
        return DEFAULT_SHIFT_HOURS;
    }

    private String resolveShiftName(AttendancePolicy policy) {
        if (shiftPolicyService != null) {
            try {
                ShiftPolicyService.ResolvedShift shift = shiftPolicyService.resolveEffectiveShift(null, policy);
                if (shift != null && shift.name() != null && !shift.name().isBlank()) {
                    return shift.name();
                }
            } catch (Exception ignored) {
                // fallback
            }
        }
        return "General Shift";
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
