package com.hrms.leave.application;

import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.dto.LeaveCalendarResponse;
import com.hrms.leave.dto.LeaveResponse;
import com.hrms.leave.infrastructure.LeaveRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class GetLeaveCalendarUseCase {

    private final LeaveRepository leaveRepo;
    private final EmployeeRepository employeeRepo;
    private final LeaveScopeHelper scopeHelper;
    private final LeaveResponseMapper mapper;

    @Transactional(readOnly = true)
    public List<LeaveCalendarResponse> execute(LocalDate start, LocalDate end) {
        return execute(start, end, null);
    }

    @Transactional(readOnly = true)
    public List<LeaveCalendarResponse> execute(LocalDate start, LocalDate end, Principal principal) {
        List<Leave> leaves = findScopedOverlappingLeaves(start, end, principal).stream()
                .filter(l -> l.getStatus() != LeaveStatus.REJECTED && l.getStatus() != LeaveStatus.CANCELLED)
                .toList();

        Map<LocalDate, List<String>> map = new HashMap<>();

        for (Leave leave : leaves) {
            if (leave.getEmployee() == null) {
                continue;
            }
            LocalDate from = leave.getStartDate().isBefore(start) ? start : leave.getStartDate();
            LocalDate to = leave.getEndDate().isAfter(end) ? end : leave.getEndDate();
            for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
                map.computeIfAbsent(d, k -> new ArrayList<>())
                        .add(leave.getEmployee().getFullName());
            }
        }

        List<LeaveCalendarResponse> result = new ArrayList<>();
        map.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> {
                    LeaveCalendarResponse res = new LeaveCalendarResponse();
                    res.setDate(entry.getKey());
                    res.setEmployeesOnLeave(entry.getValue());
                    result.add(res);
                });

        return result;
    }

    @Transactional(readOnly = true)
    public List<LeaveResponse> executeEvents(LocalDate start, LocalDate end, Principal principal) {
        Employee viewer = resolveViewer(principal);
        List<Leave> leaves = findScopedOverlappingLeaves(start, end, principal);
        return mapper.toResponseList(leaves, viewer);
    }

    private List<Leave> findScopedOverlappingLeaves(LocalDate start, LocalDate end, Principal principal) {
        if (start == null || end == null || end.isBefore(start)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Valid startDate and endDate are required");
        }
        Employee viewer = resolveViewer(principal);
        return leaveRepo.findOverlappingLeaves(start, end).stream()
                .filter(l -> l.getStartDate() != null && l.getEndDate() != null)
                .filter(l -> viewer == null || scopeHelper.canViewLeave(viewer, l))
                .sorted(Comparator.comparing(Leave::getStartDate))
                .toList();
    }

    private Employee resolveViewer(Principal principal) {
        if (principal == null || principal.getName() == null || principal.getName().isBlank()) {
            return null;
        }
        return employeeRepo.findByEmail(principal.getName())
                .filter(e -> !Boolean.TRUE.equals(e.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Employee not found"));
    }
}
