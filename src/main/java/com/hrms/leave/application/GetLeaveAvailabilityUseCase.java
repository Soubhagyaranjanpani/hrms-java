package com.hrms.leave.application;

import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.dto.LeaveAvailabilityResponse;
import com.hrms.leave.infrastructure.LeaveRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class GetLeaveAvailabilityUseCase {

    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);

    private final EmployeeRepository employeeRepo;
    private final LeaveRepository leaveRepo;
    private final LeaveScopeHelper scopeHelper;

    @Transactional(readOnly = true)
    public List<LeaveAvailabilityResponse> execute(
            LocalDate startDate,
            LocalDate endDate,
            Long employeeId,
            Principal principal) {
        Employee viewer = resolveViewer(principal);
        LocalDate start = startDate != null ? startDate : LocalDate.now();
        LocalDate end = endDate != null ? endDate : start;

        if (end.isBefore(start)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "endDate cannot be before startDate");
        }

        boolean isAdmin = scopeHelper.isAdmin(viewer);
        boolean isHr = scopeHelper.isHr(viewer);

        return leaveRepo.findOverlappingLeaves(start, end).stream()
                .filter(l -> l.getStatus() == LeaveStatus.APPROVED && l.getEmployee() != null)
                .filter(l -> employeeId == null || employeeId.equals(l.getEmployee().getId()))
                .filter(l -> {
                    Employee emp = l.getEmployee();
                    if (isAdmin) return true;
                    if (scopeHelper.isSameEmployee(viewer, emp)) return true;
                    if (isHr) return scopeHelper.isEmployeeInHrScope(viewer, emp);
                    return scopeHelper.isDirectManager(viewer, emp);
                })
                .sorted(Comparator.comparing(Leave::getStartDate, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(l -> toAvailabilityResponse(l, start, end))
                .toList();
    }

    private LeaveAvailabilityResponse toAvailabilityResponse(Leave leave, LocalDate queryStart, LocalDate queryEnd) {
        Employee emp = leave.getEmployee();
        return LeaveAvailabilityResponse.builder()
                .leaveId(leave.getId())
                .employeeId(emp.getId())
                .employeeName(emp.getFullName())
                .employeeCode(emp.getEmployeeCode())
                .leaveType(leave.getLeaveType() != null ? leave.getLeaveType().getName() : null)
                .startDate(leave.getStartDate())
                .endDate(leave.getEndDate())
                .totalDays(leave.getTotalDays())
                .isHalfDay(leave.getIsHalfDay())
                .halfDaySession(leave.getHalfDaySession())
                .summaryLabel(buildSummaryLabel(leave, queryStart, queryEnd))
                .build();
    }

    private String buildSummaryLabel(Leave leave, LocalDate queryStart, LocalDate queryEnd) {
        LocalDate today = LocalDate.now();
        if (queryStart.equals(today) && queryEnd.equals(today)) {
            return Boolean.TRUE.equals(leave.getIsHalfDay())
                    ? "On half-day leave today"
                    : "On leave today";
        }
        double days = leave.getTotalDays() != null ? leave.getTotalDays() : 1.0;
        String daysText = (days == Math.floor(days))
                ? ((long) days + (days == 1.0 ? " day" : " days"))
                : (String.format(Locale.ROOT, "%.1f", days) + " days");

        LocalDate s = leave.getStartDate();
        LocalDate e = leave.getEndDate() != null ? leave.getEndDate() : s;
        String dateSpan = (s != null && e != null && !s.equals(e))
                ? s.format(SHORT_DATE) + " - " + e.format(SHORT_DATE)
                : (s != null ? s.format(SHORT_DATE) : "");

        return daysText + " on approved leave: " + dateSpan + ".";
    }

    private Employee resolveViewer(Principal principal) {
        if (principal == null || principal.getName() == null || principal.getName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        return employeeRepo.findByEmail(principal.getName())
                .filter(e -> !Boolean.TRUE.equals(e.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Employee not found"));
    }
}
