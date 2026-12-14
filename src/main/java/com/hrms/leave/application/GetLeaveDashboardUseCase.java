package com.hrms.leave.application;

import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.dto.LeaveDashboardResponse;
import com.hrms.leave.dto.LeaveOverviewResponse;
import com.hrms.leave.dto.LeaveResponse;
import com.hrms.leave.dto.LeaveStats;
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
public class GetLeaveDashboardUseCase {

    private final EmployeeRepository employeeRepo;
    private final LeaveRepository leaveRepo;
    private final LeaveScopeHelper scopeHelper;
    private final LeaveResponseMapper mapper;
    private final GetAllLeavesUseCase getAllLeavesUseCase;
    private final GetLeaveTaskOverlapsUseCase getLeaveTaskOverlapsUseCase;

    @Transactional(readOnly = true)
    public LeaveDashboardResponse execute(Principal principal, int page, int size) {
        if (principal == null || principal.getName() == null || principal.getName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }

        Employee emp = employeeRepo.findByEmail(principal.getName())
                .filter(e -> !Boolean.TRUE.equals(e.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Employee not found"));

        int safePage = Math.max(page, 0);
        int safeSize = Math.max(size, 1);

        LeaveDashboardResponse res = new LeaveDashboardResponse();
        res.setRole(scopeHelper.normalizeRole(emp));

        List<Leave> myLeaves = leaveRepo.findByEmployeeIdAndIsDeletedFalseOrderByCreatedAtDescIdDesc(emp.getId());
        res.setMyLeaves(paginate(mapper.toResponseList(myLeaves, emp), safePage, safeSize));

        List<Employee> reports = employeeRepo.findByManager_Id(emp.getId()).stream()
                .filter(e -> !Boolean.TRUE.equals(e.getIsDeleted()))
                .toList();
        boolean actsAsManager = scopeHelper.isManager(emp) || (!scopeHelper.isHr(emp) && !scopeHelper.isAdmin(emp) && !reports.isEmpty());

        if (actsAsManager) {
            List<Leave> teamLeaves = reports.stream()
                    .flatMap(r -> leaveRepo.findByEmployeeIdAndIsDeletedFalse(r.getId()).stream())
                    .sorted(Comparator
                            .comparing(Leave::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                            .thenComparing(Leave::getId, Comparator.nullsLast(Comparator.reverseOrder())))
                    .toList();

            List<Leave> pendingAssigned = emp.getId() != null
                    ? leaveRepo.findPendingAssignedToApprover(emp.getId())
                    : List.of();
            if (pendingAssigned == null || pendingAssigned.isEmpty()) {
                pendingAssigned = leaveRepo.findByCurrentApproverAndStatusAndIsDeletedFalse(emp, LeaveStatus.PENDING);
            }

            java.util.LinkedHashMap<Long, Leave> pendingMerged = new java.util.LinkedHashMap<>();
            if (pendingAssigned != null) {
                for (Leave l : pendingAssigned) {
                    if (l != null && l.getId() != null) {
                        pendingMerged.put(l.getId(), l);
                    }
                }
            }
            for (Leave l : teamLeaves) {
                if (l != null
                        && l.getId() != null
                        && l.getStatus() == LeaveStatus.PENDING
                        && l.getCurrentApprover() == null
                        && scopeHelper.isDirectManager(emp, l.getEmployee())) {
                    pendingMerged.putIfAbsent(l.getId(), l);
                }
            }

            List<Leave> resolvedPendingList = pendingMerged.values().stream()
                    .sorted(Comparator
                            .comparing(Leave::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                            .thenComparing(Leave::getId, Comparator.nullsLast(Comparator.reverseOrder())))
                    .toList();

            res.setTeamLeaves(mapper.toResponseList(teamLeaves, emp));
            res.setPendingApprovals(mapper.toResponseList(resolvedPendingList, emp));

            List<Leave> missingTeamApprover = teamLeaves.stream()
                    .filter(l -> (l.getStatus() == LeaveStatus.PENDING || l.getStatus() == LeaveStatus.PENDING_L2)
                            && l.getCurrentApprover() == null
                            && !(l.getStatus() == LeaveStatus.PENDING && scopeHelper.isDirectManager(emp, l.getEmployee())))
                    .toList();
            res.setMissingApproverLeaves(mapper.toResponseList(missingTeamApprover, emp));
            res.setTaskOverlaps(getLeaveTaskOverlapsUseCase.execute(principal));
            res.setStats(computeStats(teamLeaves));
        } else if (scopeHelper.isHr(emp)) {
            LeaveOverviewResponse overview = getAllLeavesUseCase.executeOverview(
                    principal, null, null, null, null, null, null, null, safePage, safeSize);
            res.setAllLeaves(overview.getItems());
            res.setStats(overview.getSummary());
            res.setPendingApprovals(getAllLeavesUseCase.findPendingApprovalsForUser(principal));
            res.setMissingApproverLeaves(getAllLeavesUseCase.findPendingWithMissingApprover(principal));
            res.setTaskOverlaps(getLeaveTaskOverlapsUseCase.execute(principal));
        } else if (scopeHelper.isAdmin(emp)) {
            LeaveOverviewResponse overview = getAllLeavesUseCase.executeOverview(
                    principal, null, null, null, null, null, null, null, safePage, safeSize);
            res.setAllLeaves(overview.getItems());
            res.setStats(overview.getSummary());
            res.setPendingApprovals(List.of());
            res.setMissingApproverLeaves(getAllLeavesUseCase.findPendingWithMissingApprover(principal));
        } else {
            res.setStats(computeStats(myLeaves));
        }

        return res;
    }

    private List<LeaveResponse> paginate(List<LeaveResponse> items, int page, int size) {
        int total = items.size();
        int from = Math.min(page * size, total);
        int to = Math.min(from + size, total);
        return items.subList(from, to);
    }

    private LeaveStats computeStats(List<Leave> leaves) {
        LeaveStats stats = new LeaveStats();
        long p1 = 0;
        long p2 = 0;
        long approved = 0;
        long rejected = 0;
        long cancelled = 0;
        for (Leave l : leaves) {
            if (l.getStatus() == null) continue;
            switch (l.getStatus()) {
                case PENDING -> p1++;
                case PENDING_L2 -> p2++;
                case APPROVED -> approved++;
                case REJECTED -> rejected++;
                case CANCELLED -> cancelled++;
            }
        }
        stats.setTotal(leaves.size());
        stats.setPendingManager(p1);
        stats.setPendingHr(p2);
        stats.setPending(p1 + p2);
        stats.setApproved(approved);
        stats.setRejected(rejected);
        stats.setCancelled(cancelled);
        return stats;
    }
}
