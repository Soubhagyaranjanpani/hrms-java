package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.infrastructure.LeaveRepository;
import com.hrms.task.domain.Task;
import com.hrms.task.dto.TaskResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

@Component
@RequiredArgsConstructor
public class TaskLeaveOverlapValidator {

    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private final LeaveRepository leaveRepo;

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

        Set<LocalDate> overlapDates = new TreeSet<>();
        double overlapDays = 0.0;

        for (Leave leave : overlapping) {
            LocalDate lStart = leave.getStartDate().isBefore(start) ? start : leave.getStartDate();
            LocalDate lEnd = leave.getEndDate().isAfter(end) ? end : leave.getEndDate();
            if (Boolean.TRUE.equals(leave.getIsHalfDay()) && lStart.equals(lEnd)) {
                overlapDates.add(lStart);
                overlapDays += 0.5;
            } else {
                for (LocalDate d = lStart; !d.isAfter(lEnd); d = d.plusDays(1)) {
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

    public void populateOverlapMetadata(Task task, TaskResponse response) {
        if (task == null || response == null) {
            return;
        }
        OverlapInspection inspection = inspectOverlap(task.getAssignedTo(), task.getStartDate(), task.getDueDate());
        response.setHasApprovedLeaveOverlap(inspection.hasOverlap());
        response.setApprovedLeaveOverlapDays(inspection.overlapDays());
        response.setApprovedLeaveOverlapSummary(inspection.summary());
        response.setApprovedLeaveOverlapDates(inspection.overlapDates());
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
