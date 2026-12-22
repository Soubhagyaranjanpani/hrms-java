package com.hrms.task.application;

import com.hrms.attendance.application.AttendanceCalendarSupport;
import com.hrms.attendance.application.ShiftPolicyService;
import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.attendance.infrastructure.AttendancePolicyRepository;
import com.hrms.employee.domain.Employee;
import com.hrms.leave.domain.Holiday;
import com.hrms.leave.domain.Leave;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Read-only integration with Attendance, Leave, Holiday, and Shift/Roster rules.
 * Never mutates attendance, leave, or payroll records and never auto-extends deadlines.
 */
@Service
public class TaskCalendarPolicyService {

    private final AttendancePolicyRepository policyRepo;
    private final AttendanceCalendarSupport calendarSupport;
    private final ShiftPolicyService shiftPolicyService;

    @Autowired
    public TaskCalendarPolicyService(
            AttendancePolicyRepository policyRepo,
            AttendanceCalendarSupport calendarSupport,
            ShiftPolicyService shiftPolicyService) {
        this.policyRepo = policyRepo;
        this.calendarSupport = calendarSupport;
        this.shiftPolicyService = shiftPolicyService;
    }

    public record WorkingDayBreakdown(
            int expectedWorkingDays,
            int approvedLeaveDaysExcluded,
            int holidayOrWeeklyOffDaysExcluded,
            Set<LocalDate> nonWorkingDates
    ) {}

    public record PreloadedCalendarContext(
            AttendancePolicy policy,
            List<Holiday> holidays,
            Map<Long, List<Leave>> approvedLeavesByEmployee
    ) {}

    public PreloadedCalendarContext preloadCalendarContext(
            Collection<Long> employeeIds, LocalDate start, LocalDate end) {
        AttendancePolicy policy = getActivePolicyOrNull();
        if (start == null || end == null || end.isBefore(start)) {
            return new PreloadedCalendarContext(policy, List.of(), Map.of());
        }
        List<Holiday> holidays = calendarSupport != null
                ? calendarSupport.fetchActiveHolidays(start, end)
                : List.of();
        Map<Long, List<Leave>> leaves = calendarSupport != null
                ? calendarSupport.getApprovedLeavesForEmployees(employeeIds, start, end)
                : Map.of();
        return new PreloadedCalendarContext(policy, holidays != null ? holidays : List.of(), leaves != null ? leaves : Map.of());
    }

    public AttendancePolicy getActivePolicyOrNull() {
        if (policyRepo == null) return null;
        return policyRepo.findFirstByIsActiveTrueOrderByIdDesc().orElse(null);
    }

    public boolean isNonWorkingDay(Employee employee, LocalDate date) {
        if (employee == null || date == null) return false;
        if (employee.getJoiningDate() != null && date.isBefore(employee.getJoiningDate())) {
            return true;
        }
        AttendancePolicy policy = getActivePolicyOrNull();
        if (calendarSupport != null) {
            if (calendarSupport.isWeeklyOff(date, policy, employee)) {
                return true;
            }
            if (calendarSupport.isHolidayForEmployee(employee, date)) {
                return true;
            }
            List<Leave> leaves = calendarSupport.getApprovedLeaves(employee, date, date);
            for (Leave leave : leaves) {
                if (!calendarSupport.isHalfDayLeave(leave)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Computes expected working days between start and end (inclusive), respecting:
     * - employee joiningDate
     * - weekly off policy
     * - branch/company holidays
     * - approved full-day leaves (excluded so reporting consistency is never penalized)
     */
    public WorkingDayBreakdown evaluateWorkingDays(Employee employee, LocalDate start, LocalDate end) {
        if (employee == null || start == null || end == null || end.isBefore(start)) {
            return new WorkingDayBreakdown(0, 0, 0, Set.of());
        }
        LocalDate effectiveStart = (employee.getJoiningDate() != null && employee.getJoiningDate().isAfter(start))
                ? employee.getJoiningDate()
                : start;
        if (effectiveStart.isAfter(end)) {
            return new WorkingDayBreakdown(0, 0, 0, Set.of());
        }

        AttendancePolicy policy = getActivePolicyOrNull();
        List<Holiday> holidays = calendarSupport != null
                ? calendarSupport.fetchActiveHolidays(effectiveStart, end)
                : List.of();
        List<Leave> approvedLeaves = calendarSupport != null
                ? calendarSupport.getApprovedLeaves(employee, effectiveStart, end)
                : List.of();
        return evaluateWorkingDaysFromPreloaded(employee, effectiveStart, end, policy, holidays, approvedLeaves);
    }

    public WorkingDayBreakdown evaluateWorkingDays(
            Employee employee, LocalDate start, LocalDate end, PreloadedCalendarContext ctx) {
        if (ctx == null) {
            return evaluateWorkingDays(employee, start, end);
        }
        if (employee == null || start == null || end == null || end.isBefore(start)) {
            return new WorkingDayBreakdown(0, 0, 0, Set.of());
        }
        LocalDate effectiveStart = (employee.getJoiningDate() != null && employee.getJoiningDate().isAfter(start))
                ? employee.getJoiningDate()
                : start;
        if (effectiveStart.isAfter(end)) {
            return new WorkingDayBreakdown(0, 0, 0, Set.of());
        }
        List<Leave> empLeaves = employee.getId() != null
                ? ctx.approvedLeavesByEmployee().getOrDefault(employee.getId(), List.of())
                : List.of();
        return evaluateWorkingDaysFromPreloaded(employee, effectiveStart, end, ctx.policy(), ctx.holidays(), empLeaves);
    }

    private WorkingDayBreakdown evaluateWorkingDaysFromPreloaded(
            Employee employee,
            LocalDate effectiveStart,
            LocalDate end,
            AttendancePolicy policy,
            List<Holiday> holidays,
            List<Leave> approvedLeaves) {
        Map<LocalDate, Leave> leaveByDate = calendarSupport != null
                ? calendarSupport.indexApprovedLeavesByDate(approvedLeaves, effectiveStart, end)
                : Map.of();

        int workingDays = 0;
        int leaveDaysExcluded = 0;
        int holidayOrOffDaysExcluded = 0;
        Set<LocalDate> nonWorking = new HashSet<>();

        for (LocalDate d = effectiveStart; !d.isAfter(end); d = d.plusDays(1)) {
            boolean isWeeklyOff = calendarSupport != null
                    ? calendarSupport.isWeeklyOff(d, policy, employee)
                    : (d.getDayOfWeek().getValue() >= 6);
            boolean isHoliday = calendarSupport != null
                    && calendarSupport.isHolidayForEmployee(employee, d, holidays);

            if (isWeeklyOff || isHoliday) {
                holidayOrOffDaysExcluded++;
                nonWorking.add(d);
                continue;
            }

            Leave leave = leaveByDate.get(d);
            if (leave != null && (calendarSupport == null || !calendarSupport.isHalfDayLeave(leave))) {
                leaveDaysExcluded++;
                nonWorking.add(d);
                continue;
            }

            workingDays++;
        }

        return new WorkingDayBreakdown(workingDays, leaveDaysExcluded, holidayOrOffDaysExcluded, nonWorking);
    }

    public List<String> inspectSchedulingWarnings(Employee employee, LocalDateTime startDate, LocalDateTime dueDate) {
        if (employee == null) return List.of();
        List<String> warnings = new ArrayList<>();
        AttendancePolicy policy = getActivePolicyOrNull();
        if (startDate != null && calendarSupport != null) {
            LocalDate sd = startDate.toLocalDate();
            if (calendarSupport.isWeeklyOff(sd, policy, employee)) {
                warnings.add("Start date (" + sd + ") falls on a configured weekly off");
            } else if (calendarSupport.isHolidayForEmployee(employee, sd)) {
                warnings.add("Start date (" + sd + ") falls on a company/branch holiday");
            }
        }
        if (dueDate != null && calendarSupport != null) {
            LocalDate dd = dueDate.toLocalDate();
            if (calendarSupport.isWeeklyOff(dd, policy, employee)) {
                warnings.add("Due date (" + dd + ") falls on a configured weekly off");
            } else if (calendarSupport.isHolidayForEmployee(employee, dd)) {
                warnings.add("Due date (" + dd + ") falls on a company/branch holiday");
            }
        }
        return warnings;
    }

    public String getEffectiveShiftLabel(Employee employee) {
        if (shiftPolicyService == null) return null;
        try {
            AttendancePolicy policy = getActivePolicyOrNull();
            if (policy != null && policy.getShiftCode() != null) {
                return policy.getShiftCode();
            }
        } catch (Exception ignored) {
        }
        return null;
    }
}
