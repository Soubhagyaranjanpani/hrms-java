package com.hrms.leave.engine;

import com.hrms.employee.domain.Employee;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.LeavePolicy;
import com.hrms.leave.domain.enums.HalfDaySession;
import com.hrms.leave.dto.LeaveApplyRequest;

import java.time.LocalDate;
import java.util.Set;

public interface LeavePolicyEngine {

    void validate(LeaveApplyRequest request, Employee employee, LeavePolicy policy);

    double calculateLeaveDays(LeaveApplyRequest request, LeavePolicy policy);

    default double calculateLeaveDays(LeaveApplyRequest request, Employee employee, LeavePolicy policy) {
        return calculateLeaveDays(request, policy);
    }

    Set<LocalDate> resolveChargeableDates(Leave leave, LeavePolicy policy);

    default LocalDate calculateJoiningBackOn(
            LocalDate start,
            LocalDate end,
            boolean isHalfDay,
            HalfDaySession halfDaySession,
            Employee employee) {
        LocalDate effectiveEnd = isHalfDay ? start : (end != null ? end : start);
        if (effectiveEnd == null) {
            return null;
        }
        if (isHalfDay && halfDaySession == HalfDaySession.MORNING) {
            return effectiveEnd;
        }
        return effectiveEnd.plusDays(1);
    }

    default Set<LocalDate> resolveChargeableDates(
            LocalDate start, LocalDate end, Employee employee, LeavePolicy policy) {
        if (start == null || end == null) {
            return Set.of();
        }
        Leave probe = new Leave();
        probe.setStartDate(start);
        probe.setEndDate(end);
        probe.setEmployee(employee);
        return resolveChargeableDates(probe, policy);
    }
}
