package com.hrms.leave.application;

import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.dto.LeaveResponse;
import com.hrms.leave.infrastructure.LeaveRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.Comparator;
import java.util.List;

@Service
@RequiredArgsConstructor
public class GetTeamLeavesUseCase {

    private final EmployeeRepository employeeRepo;
    private final LeaveRepository leaveRepo;
    private final LeaveScopeHelper scopeHelper;
    private final LeaveResponseMapper mapper;

    @Transactional(readOnly = true)
    public List<LeaveResponse> execute(Principal principal) {
        return execute(principal, null);
    }

    @Transactional(readOnly = true)
    public List<LeaveResponse> execute(Principal principal, LeaveStatus status) {
        if (principal == null || principal.getName() == null || principal.getName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }

        Employee viewer = employeeRepo.findByEmail(principal.getName())
                .filter(e -> !Boolean.TRUE.equals(e.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Manager not found"));

        List<Employee> team = employeeRepo.findByManager_Id(viewer.getId()).stream()
                .filter(e -> !Boolean.TRUE.equals(e.getIsDeleted()))
                .toList();

        if (!scopeHelper.isManager(viewer) && !scopeHelper.isHr(viewer) && !scopeHelper.isAdmin(viewer) && team.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Only Managers, HR, or Admins can view team leave requests");
        }

        List<Leave> directTeamLeaves = team.stream()
                .flatMap(emp -> leaveRepo.findByEmployeeIdAndIsDeletedFalse(emp.getId()).stream())
                .toList();

        List<Leave> assignedPending = viewer.getId() != null
                ? leaveRepo.findPendingAssignedToApprover(viewer.getId())
                : List.of();

        java.util.LinkedHashMap<Long, Leave> merged = new java.util.LinkedHashMap<>();
        for (Leave l : directTeamLeaves) {
            if (l != null && l.getId() != null) merged.put(l.getId(), l);
        }
        if (assignedPending != null) {
            for (Leave l : assignedPending) {
                if (l != null && l.getId() != null) merged.putIfAbsent(l.getId(), l);
            }
        }

        List<Leave> leaves = merged.values().stream()
                .filter(l -> status == null || l.getStatus() == status)
                .sorted(Comparator
                        .comparing(Leave::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(Leave::getId, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();

        return mapper.toResponseList(leaves, viewer);
    }
}
