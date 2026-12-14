package com.hrms.leave.engine;

import com.hrms.attendance.application.AttendanceCalendarSupport;
import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.attendance.infrastructure.AttendancePolicyRepository;
import com.hrms.employee.domain.Employee;
import com.hrms.leave.application.LeaveScopeHelper;
import com.hrms.leave.domain.Holiday;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.LeavePolicy;
import com.hrms.leave.domain.enums.HalfDaySession;
import com.hrms.leave.dto.LeaveApplyRequest;
import com.hrms.leave.infrastructure.HolidayRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Component
@RequiredArgsConstructor
public class LeavePolicyEngineImpl implements LeavePolicyEngine {

    private final HolidayRepository holidayRepo;
    private final LeaveScopeHelper scopeHelper;

    @Autowired(required = false)
    private AttendancePolicyRepository attendancePolicyRepo;

    @Override
    public void validate(LeaveApplyRequest request, Employee employee, LeavePolicy policy) {

        LocalDate start = request.getStartDate();
        LocalDate end = request.getEndDate();

        if (start.isAfter(end)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Start date cannot be after end date");
        }

        if (Boolean.FALSE.equals(policy.getAllowBackdatedLeave())
                && start.isBefore(LocalDate.now())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Backdated leave is not allowed by this policy");
        }

        boolean halfDay = Boolean.TRUE.equals(request.getIsHalfDay());
        if (halfDay) {
            if (!Boolean.TRUE.equals(policy.getAllowHalfDay())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Half-day leave is not allowed by the active policy for this leave type");
            }
            if (!start.equals(end)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Half-day leave is allowed only for a single day");
            }
            if (request.getHalfDaySession() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Half-day session (MORNING or AFTERNOON) is required");
            }
        }

        long calendarDays = ChronoUnit.DAYS.between(start, end) + 1;
        if (policy.getMaxLeaveDaysPerRequest() != null && policy.getMaxLeaveDaysPerRequest() > 0) {
            double effectiveDays = halfDay ? 0.5 : calculateLeaveDays(request, employee, policy);
            if (effectiveDays > policy.getMaxLeaveDaysPerRequest()
                    || (effectiveDays == 0 && calendarDays > policy.getMaxLeaveDaysPerRequest())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Exceeds maximum allowed leave days (" + policy.getMaxLeaveDaysPerRequest() + ") per request");
            }
        }
    }

    @Override
    public double calculateLeaveDays(LeaveApplyRequest request, LeavePolicy policy) {
        return calculateLeaveDays(request, null, policy);
    }

    @Override
    public double calculateLeaveDays(LeaveApplyRequest request, Employee employee, LeavePolicy policy) {
        LocalDate start = request.getStartDate();
        LocalDate end = request.getEndDate();
        boolean halfDay = Boolean.TRUE.equals(request.getIsHalfDay());

        Set<LocalDate> chargeableDates = resolveChargeableDates(start, end, employee, policy);
        if (halfDay) {
            return chargeableDates.contains(start) ? 0.5 : 0.0;
        }
        return (double) chargeableDates.size();
    }

    @Override
    public Set<LocalDate> resolveChargeableDates(Leave leave, LeavePolicy policy) {
        if (leave == null || leave.getStartDate() == null || leave.getEndDate() == null) {
            return Set.of();
        }
        return resolveChargeableDates(leave.getStartDate(), leave.getEndDate(), leave.getEmployee(), policy);
    }

    @Override
    public Set<LocalDate> resolveChargeableDates(
            LocalDate start,
            LocalDate end,
            Employee employee,
            LeavePolicy policy) {

        Set<LocalDate> holidays = fetchApplicableHolidays(start, end, employee);
        String weeklyOffRule = resolveWeeklyOffRule();
        boolean includeHolidays = policy != null && Boolean.TRUE.equals(policy.getHolidayIncludedInLeave());
        boolean includeWeekends = policy != null && Boolean.TRUE.equals(policy.getWeekendIncludedInLeave());
        boolean sandwichEnabled = policy != null && Boolean.TRUE.equals(policy.getSandwichPolicyEnabled());

        Set<LocalDate> chargeableDates = new LinkedHashSet<>();

        for (LocalDate date = start; !date.isAfter(end); date = date.plusDays(1)) {
            boolean isWeekend = isWeekend(date, weeklyOffRule);
            boolean isHoliday = holidays.contains(date);

            if (!includeHolidays && isHoliday) {
                continue;
            }
            if (!includeWeekends && isWeekend) {
                continue;
            }
            chargeableDates.add(date);
        }

        if (sandwichEnabled && !chargeableDates.isEmpty()) {
            LocalDate firstCharged = null;
            LocalDate lastCharged = null;
            for (LocalDate d : chargeableDates) {
                if (firstCharged == null || d.isBefore(firstCharged)) {
                    firstCharged = d;
                }
                if (lastCharged == null || d.isAfter(lastCharged)) {
                    lastCharged = d;
                }
            }
            if (firstCharged != null && lastCharged != null) {
                for (LocalDate date = firstCharged; !date.isAfter(lastCharged); date = date.plusDays(1)) {
                    if ((isWeekend(date, weeklyOffRule) || holidays.contains(date)) && !chargeableDates.contains(date)) {
                        chargeableDates.add(date);
                    }
                }
            }
        }

        return chargeableDates;
    }

    @Override
    public LocalDate calculateJoiningBackOn(
            LocalDate start,
            LocalDate end,
            boolean isHalfDay,
            HalfDaySession halfDaySession,
            Employee employee) {
        LocalDate effectiveEnd = isHalfDay ? start : (end != null ? end : start);
        if (effectiveEnd == null) {
            return null;
        }

        String weeklyOffRule = resolveWeeklyOffRule();
        Set<LocalDate> holidays = fetchApplicableHolidays(effectiveEnd, effectiveEnd.plusDays(60), employee);

        LocalDate candidate = (isHalfDay && halfDaySession == HalfDaySession.MORNING)
                ? effectiveEnd
                : effectiveEnd.plusDays(1);

        for (int i = 0; i < 60; i++) {
            if (!isWeekend(candidate, weeklyOffRule) && !holidays.contains(candidate)) {
                return candidate;
            }
            candidate = candidate.plusDays(1);
        }
        return candidate;
    }

    private Set<LocalDate> fetchApplicableHolidays(LocalDate start, LocalDate end, Employee employee) {
        List<Holiday> raw = holidayRepo.findByDateBetween(start, end);
        if (raw == null || raw.isEmpty()) {
            return Set.of();
        }
        Long empBranchId = scopeHelper.resolveBranchId(employee);
        Set<LocalDate> dates = new LinkedHashSet<>();
        for (Holiday h : raw) {
            if (h == null || h.getDate() == null) {
                continue;
            }
            if (Boolean.TRUE.equals(h.getIsDeleted()) || Boolean.FALSE.equals(h.getIsActive())) {
                continue;
            }
            if (h.getBranch() == null || (empBranchId != null && empBranchId.equals(h.getBranch().getId()))) {
                dates.add(h.getDate());
            }
        }
        return dates;
    }

    private String resolveWeeklyOffRule() {
        if (attendancePolicyRepo == null) {
            return "SAT_SUN";
        }
        AttendancePolicy policy = attendancePolicyRepo.findFirstByIsActiveTrueOrderByIdDesc().orElse(null);
        if (policy == null || policy.getWeeklyOffPolicy() == null) {
            return "SAT_SUN";
        }
        return policy.getWeeklyOffPolicy().trim().toUpperCase(Locale.ROOT);
    }

    private boolean isWeekend(LocalDate date, String weeklyOffRule) {
        return AttendanceCalendarSupport.evaluateWeeklyOffRule(date, weeklyOffRule, null);
    }
}
