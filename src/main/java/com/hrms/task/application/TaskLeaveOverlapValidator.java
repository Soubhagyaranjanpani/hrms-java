package com.hrms.task.application;

import com.hrms.attendance.application.AttendanceCalendarSupport;
import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.attendance.infrastructure.AttendancePolicyRepository;
import com.hrms.employee.domain.Employee;
import com.hrms.leave.domain.Holiday;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.infrastructure.LeaveRepository;
import com.hrms.task.domain.Task;
import com.hrms.task.dto.BulkTaskResponse;
import com.hrms.task.dto.TaskResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class TaskLeaveOverlapValidator {

    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private final LeaveRepository leaveRepo;

    @Autowired(required = false)
    private AttendanceCalendarSupport calendarSupport;

    @Autowired(required = false)
    private AttendancePolicyRepository attendancePolicyRepo;

    public OverlapInspection inspectOverlap(Employee employee, LocalDateTime startDate, LocalDateTime dueDate) {
        LocalDate start = startDate != null
                ? startDate.toLocalDate()
                : (dueDate != null ? dueDate.toLocalDate() : null);
        LocalDate end = dueDate != null ? dueDate.toLocalDate() : start;

        if (employee == null || start == null || end == null || end.isBefore(start)) {
            return new OverlapInspection(false, 0.0, null, List.of());
        }

        List<Leave> overlapping = leaveRepo
                .findByEmployeeAndStartDateLessThanEqualAndEndDateGreaterThanEqual(employee, end, start)
                .stream()
                .filter(l -> l != null && !Boolean.TRUE.equals(l.getIsDeleted()))
                .filter(l -> l.getStatus() == LeaveStatus.APPROVED)
                .filter(l -> l.getStartDate() != null && l.getEndDate() != null)
                .toList();

        if (overlapping.isEmpty()) {
            return new OverlapInspection(false, 0.0, null, List.of());
        }

        return inspectOverlappingLeaves(employee, start, end, overlapping);
    }

    public void populateOverlapMetadataBatch(List<Task> tasks, Map<Long, TaskResponse> responsesByTaskId) {
        if (tasks == null || tasks.isEmpty() || responsesByTaskId == null || responsesByTaskId.isEmpty()) {
            return;
        }
        Set<Long> empIds = tasks.stream()
                .map(Task::getAssignedTo)
                .filter(Objects::nonNull)
                .map(Employee::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (empIds.isEmpty()) {
            return;
        }

        LocalDate minStart = null;
        LocalDate maxEnd = null;
        for (Task t : tasks) {
            if (t.getAssignedTo() == null) continue;
            LocalDate start = t.getStartDate() != null
                    ? t.getStartDate().toLocalDate()
                    : (t.getDueDate() != null ? t.getDueDate().toLocalDate() : null);
            LocalDate end = resolveEffectiveEndDate(t, start);
            if (start == null || end == null || end.isBefore(start)) continue;
            if (minStart == null || start.isBefore(minStart)) minStart = start;
            if (maxEnd == null || end.isAfter(maxEnd)) maxEnd = end;
        }
        if (minStart == null || maxEnd == null) {
            return;
        }

        Map<Long, List<Leave>> leavesByEmp = new HashMap<>();
        for (Leave l : leaveRepo.findApprovedOverlappingLeavesForEmployees(empIds, LeaveStatus.APPROVED, minStart, maxEnd)) {
            if (l.getEmployee() != null && l.getEmployee().getId() != null) {
                leavesByEmp.computeIfAbsent(l.getEmployee().getId(), k -> new ArrayList<>()).add(l);
            }
        }

        for (Task t : tasks) {
            TaskResponse res = t.getId() != null ? responsesByTaskId.get(t.getId()) : null;
            Employee emp = t.getAssignedTo();
            if (res == null || emp == null || emp.getId() == null) continue;

            LocalDate start = t.getStartDate() != null
                    ? t.getStartDate().toLocalDate()
                    : (t.getDueDate() != null ? t.getDueDate().toLocalDate() : null);
            LocalDate end = resolveEffectiveEndDate(t, start);
            if (start == null || end == null || end.isBefore(start)) continue;

            List<Leave> empLeaves = leavesByEmp.getOrDefault(emp.getId(), List.of()).stream()
                    .filter(l -> l.getStartDate() != null && l.getEndDate() != null)
                    .filter(l -> !l.getStartDate().isAfter(end) && !l.getEndDate().isBefore(start))
                    .toList();
            if (empLeaves.isEmpty()) continue;

            OverlapInspection inspection = inspectOverlappingLeaves(emp, start, end, empLeaves);
            res.setHasApprovedLeaveOverlap(inspection.hasOverlap());
            res.setApprovedLeaveOverlapDays(inspection.overlapDays());
            res.setApprovedLeaveOverlapSummary(inspection.summary());
            res.setApprovedLeaveOverlapDates(inspection.overlapDates());
        }
    }

    private OverlapInspection inspectOverlappingLeaves(
            Employee employee, LocalDate start, LocalDate end, List<Leave> overlapping) {
        Set<LocalDate> overlapDates = new TreeSet<>();
        double overlapDays = 0.0;

        AttendancePolicy activePolicy = attendancePolicyRepo != null
                ? attendancePolicyRepo.findFirstByIsActiveTrueOrderByIdDesc().orElse(null)
                : null;
        List<Holiday> holidays = calendarSupport != null
                ? calendarSupport.fetchActiveHolidays(start, end)
                : List.of();

        for (Leave leave : overlapping) {
            LocalDate lStart = leave.getStartDate().isBefore(start) ? start : leave.getStartDate();
            LocalDate lEnd = leave.getEndDate().isAfter(end) ? end : leave.getEndDate();
            boolean halfDay = calendarSupport != null
                    ? calendarSupport.isHalfDayLeave(leave)
                    : Boolean.TRUE.equals(leave.getIsHalfDay());
            if (halfDay && lStart.equals(lEnd)) {
                if (isNonWorkingDay(employee, lStart, activePolicy, holidays)) {
                    continue;
                }
                if (overlapDates.add(lStart)) {
                    overlapDays += 0.5;
                }
            } else {
                for (LocalDate d = lStart; !d.isAfter(lEnd); d = d.plusDays(1)) {
                    if (isNonWorkingDay(employee, d, activePolicy, holidays)) {
                        continue;
                    }
                    if (overlapDates.add(d)) {
                        overlapDays += 1.0;
                    }
                }
            }
        }

        if (overlapDates.isEmpty()) {
            return new OverlapInspection(false, 0.0, null, List.of());
        }

        List<LocalDate> sortedDates = new ArrayList<>(overlapDates);
        String summary = buildSummary(employee, sortedDates, overlapDays);
        return new OverlapInspection(true, overlapDays, summary, sortedDates);
    }

    public void assertNoApprovedLeaveOverlap(Employee employee, LocalDateTime startDate, LocalDateTime dueDate) {
        OverlapInspection inspection = inspectOverlap(employee, startDate, dueDate);
        if (inspection.hasOverlap()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, inspection.summary());
        }
    }

    /**
     * Checks approved leave overlap for bulk operations. Returns {@code true} when the caller
     * should skip this (task, assignee) pair and records the reason in {@code skipped}.
     */
    public boolean shouldSkipForLeaveOverlap(Employee assignee,
                                             String taskTitle,
                                             LocalDateTime startDate,
                                             LocalDateTime dueDate,
                                             boolean skipOnLeaveOverlap,
                                             List<BulkTaskResponse.BulkTaskFailure> skipped) {
        OverlapInspection inspection = inspectOverlap(assignee, startDate, dueDate);
        if (!inspection.hasOverlap()) {
            return false;
        }
        if (skipOnLeaveOverlap) {
            skipped.add(new BulkTaskResponse.BulkTaskFailure(
                    taskTitle,
                    assignee.getId(),
                    assignee.getFullName(),
                    inspection.summary()
            ));
            return true;
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT, inspection.summary());
    }

    public void populateOverlapMetadata(Task task, TaskResponse response) {
        if (task == null || response == null) {
            return;
        }
        LocalDateTime effectiveDue = task.getEffectiveDueDate() != null ? task.getEffectiveDueDate() : task.getDueDate();
        OverlapInspection inspection = inspectOverlap(task.getAssignedTo(), task.getStartDate(), effectiveDue);
        response.setHasApprovedLeaveOverlap(inspection.hasOverlap());
        response.setApprovedLeaveOverlapDays(inspection.overlapDays());
        response.setApprovedLeaveOverlapSummary(inspection.summary());
        response.setApprovedLeaveOverlapDates(inspection.overlapDates());
    }

    private LocalDate resolveEffectiveEndDate(Task task, LocalDate fallbackStart) {
        LocalDateTime due = task.getEffectiveDueDate() != null ? task.getEffectiveDueDate() : task.getDueDate();
        return due != null ? due.toLocalDate() : fallbackStart;
    }

    private boolean isNonWorkingDay(Employee employee, LocalDate date, AttendancePolicy policy, List<Holiday> holidays) {
        if (calendarSupport == null || date == null) {
            return false;
        }
        return calendarSupport.isWeeklyOff(date, policy, employee)
                || calendarSupport.isHolidayForEmployee(employee, date, holidays);
    }

    private String buildSummary(Employee employee, List<LocalDate> dates, double overlapDays) {
        String name = employee.getFullName();
        String first = dates.get(0).format(SHORT_DATE);
        String last = dates.get(dates.size() - 1).format(SHORT_DATE);
        String range = dates.size() == 1 ? first : (first + " - " + last);
        String daysText = (overlapDays == Math.floor(overlapDays))
                ? ((long) overlapDays + (overlapDays == 1.0 ? " day" : " days"))
                : (String.format(Locale.ROOT, "%.1f", overlapDays) + " days");
        return name + " has approved leave (" + daysText + ") overlapping on " + range;
    }

    public record OverlapInspection(
            boolean hasOverlap,
            double overlapDays,
            String summary,
            List<LocalDate> overlapDates
    ) {}
}
