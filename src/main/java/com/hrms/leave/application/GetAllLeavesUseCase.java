package com.hrms.leave.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.hrms.common.dto.response.ApiResponse;
import com.hrms.common.utils.ResponseUtils;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.dto.LeaveOverviewResponse;
import com.hrms.leave.dto.LeaveResponse;
import com.hrms.leave.dto.LeaveStats;
import com.hrms.leave.infrastructure.LeaveRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class GetAllLeavesUseCase {

    private final LeaveRepository leaveRepo;
    private final EmployeeRepository employeeRepo;
    private final LeaveScopeHelper scopeHelper;
    private final LeaveResponseMapper mapper;

    public ApiResponse<List<LeaveResponse>> execute(LeaveStatus status, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size);
        Page<LeaveResponse> leaves = leaveRepo.findAllProjected(status, pageable);
        return ResponseUtils.createSuccessResponse(
                leaves.getContent(),
                new TypeReference<>() {}
        );
    }

    @Transactional(readOnly = true)
    public ApiResponse<List<LeaveResponse>> executeScoped(
            Principal principal,
            LeaveStatus status,
            Long branchId,
            Long departmentId,
            Long leaveTypeId,
            LocalDate startDate,
            LocalDate endDate,
            String search,
            int page,
            int size) {
        LeaveOverviewResponse overview = executeOverview(
                principal, status, branchId, departmentId, leaveTypeId, startDate, endDate, search, page, size);
        return ResponseUtils.createSuccessResponse(
                overview.getItems(),
                new TypeReference<>() {}
        );
    }

    @Transactional(readOnly = true)
    public LeaveOverviewResponse executeOverview(
            Principal principal,
            LeaveStatus status,
            Long branchId,
            Long departmentId,
            Long leaveTypeId,
            LocalDate startDate,
            LocalDate endDate,
            String search,
            int page,
            int size) {
        Employee viewer = resolveViewer(principal);
        boolean isAdmin = scopeHelper.isAdmin(viewer);
        boolean isHr = scopeHelper.isHr(viewer);
        if (!isAdmin && !isHr) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Only HR or Admin can view organization leave records");
        }

        List<Leave> scoped = leaveRepo.findByIsDeletedFalse().stream()
                .filter(l -> l.getEmployee() != null)
                .filter(l -> isAdmin || scopeHelper.isEmployeeInHrScope(viewer, l.getEmployee())
                        || (l.getCurrentApprover() != null && scopeHelper.isSameEmployee(viewer, l.getCurrentApprover())))
                .filter(l -> branchId == null || branchId.equals(scopeHelper.resolveBranchId(l.getEmployee())))
                .filter(l -> departmentId == null || departmentId.equals(scopeHelper.resolveDepartmentId(l.getEmployee())))
                .filter(l -> leaveTypeId == null || (l.getLeaveType() != null && leaveTypeId.equals(l.getLeaveType().getId())))
                .filter(l -> startDate == null || (l.getEndDate() != null && !l.getEndDate().isBefore(startDate)))
                .filter(l -> endDate == null || (l.getStartDate() != null && !l.getStartDate().isAfter(endDate)))
                .filter(l -> matchesSearch(l, search))
                .sorted(Comparator
                        .comparing(Leave::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(Leave::getId, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();

        // Compute summary totals across the entire authorized dataset before status filter/pagination
        LeaveStats summary = computeStats(scoped);
        long missingApproverCount = scoped.stream()
                .filter(this::isUnrecoverableMissingApprover)
                .count();

        List<Leave> filtered = status == null
                ? scoped
                : scoped.stream().filter(l -> l.getStatus() == status).toList();

        int safePage = Math.max(page, 0);
        int safeSize = Math.max(size, 1);
        int totalElements = filtered.size();
        int totalPages = totalElements == 0 ? 0 : (int) Math.ceil((double) totalElements / safeSize);
        int fromIndex = Math.min(safePage * safeSize, totalElements);
        int toIndex = Math.min(fromIndex + safeSize, totalElements);

        List<LeaveResponse> pageItems = mapper.toResponseList(filtered.subList(fromIndex, toIndex), viewer);

        return LeaveOverviewResponse.builder()
                .items(pageItems)
                .page(safePage)
                .size(safeSize)
                .totalElements(totalElements)
                .totalPages(totalPages)
                .summary(summary)
                .missingApproverCount(missingApproverCount)
                .build();
    }

    @Transactional(readOnly = true)
    public List<LeaveResponse> findPendingApprovalsForUser(Principal principal) {
        Employee viewer = resolveViewer(principal);
        if (viewer == null || viewer.getId() == null) {
            return List.of();
        }
        List<Leave> assigned = leaveRepo.findPendingAssignedToApprover(viewer.getId());
        if (assigned == null || assigned.isEmpty()) {
            // Fallback for mocks or non-custom callers expecting legacy repository methods
            if (scopeHelper.isHr(viewer)) {
                java.util.List<Leave> fallback = new java.util.ArrayList<>();
                java.util.List<Leave> l2 = leaveRepo.findByCurrentApproverAndStatusAndIsDeletedFalse(viewer, LeaveStatus.PENDING_L2);
                java.util.List<Leave> l1 = leaveRepo.findByCurrentApproverAndStatusAndIsDeletedFalse(viewer, LeaveStatus.PENDING);
                if (l2 != null) fallback.addAll(l2);
                if (l1 != null) fallback.addAll(l1);
                assigned = fallback;
            } else if (scopeHelper.isManager(viewer)) {
                assigned = leaveRepo.findByCurrentApproverAndStatusAndIsDeletedFalse(viewer, LeaveStatus.PENDING);
            }
        }

        java.util.LinkedHashMap<Long, Leave> merged = new java.util.LinkedHashMap<>();
        if (assigned != null) {
            for (Leave l : assigned) {
                if (l != null && l.getId() != null) {
                    merged.put(l.getId(), l);
                }
            }
        }

        // Also include direct reports' PENDING requests whose currentApprover was null (legacy records)
        List<Employee> reports = employeeRepo.findByManager_Id(viewer.getId());
        if (reports != null) {
            for (Employee report : reports) {
                if (report == null || report.getId() == null || Boolean.TRUE.equals(report.getIsDeleted())) {
                    continue;
                }
                List<Leave> reportLeaves = leaveRepo.findByEmployeeIdAndIsDeletedFalse(report.getId());
                if (reportLeaves == null) {
                    continue;
                }
                for (Leave l : reportLeaves) {
                    if (l != null
                            && l.getId() != null
                            && !Boolean.TRUE.equals(l.getIsDeleted())
                            && l.getStatus() == LeaveStatus.PENDING
                            && l.getCurrentApprover() == null) {
                        merged.putIfAbsent(l.getId(), l);
                    }
                }
            }
        }

        List<Leave> sorted = merged.values().stream()
                .filter(l -> !Boolean.TRUE.equals(l.getIsDeleted()))
                .filter(l -> l.getStatus() == LeaveStatus.PENDING || l.getStatus() == LeaveStatus.PENDING_L2)
                .sorted(Comparator
                        .comparing(Leave::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(Leave::getId, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
        return mapper.toResponseList(sorted, viewer);
    }

    @Transactional(readOnly = true)
    public List<LeaveResponse> findPendingWithMissingApprover(Principal principal) {
        Employee viewer = resolveViewer(principal);
        boolean isAdmin = scopeHelper.isAdmin(viewer);
        boolean isHr = scopeHelper.isHr(viewer);
        if (!isAdmin && !isHr) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Only HR or Admin can inspect pending requests missing an approver");
        }
        List<Leave> missing = leaveRepo.findPendingWithMissingApprover().stream()
                .filter(l -> isAdmin || scopeHelper.isEmployeeInHrScope(viewer, l.getEmployee()))
                .filter(this::isUnrecoverableMissingApprover)
                .toList();
        return mapper.toResponseList(missing, viewer);
    }

    private boolean isUnrecoverableMissingApprover(Leave l) {
        if (l == null || l.getCurrentApprover() != null) {
            return false;
        }
        if (!(l.getStatus() == LeaveStatus.PENDING || l.getStatus() == LeaveStatus.PENDING_L2)) {
            return false;
        }
        return !(l.getStatus() == LeaveStatus.PENDING
                && l.getEmployee() != null
                && l.getEmployee().getManager() != null
                && !Boolean.TRUE.equals(l.getEmployee().getManager().getIsDeleted())
                && !Boolean.FALSE.equals(l.getEmployee().getManager().getIsActive()));
    }

    private LeaveStats computeStats(List<Leave> leaves) {
        LeaveStats stats = new LeaveStats();
        long p1 = 0;
        long p2 = 0;
        long approved = 0;
        long rejected = 0;
        long cancelled = 0;

        for (Leave l : leaves) {
            if (l.getStatus() == null) {
                continue;
            }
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

    private boolean matchesSearch(Leave leave, String search) {
        if (search == null || search.isBlank()) {
            return true;
        }
        String q = search.trim().toLowerCase(Locale.ROOT);
        Employee emp = leave.getEmployee();
        if (emp != null) {
            if (emp.getFullName().toLowerCase(Locale.ROOT).contains(q)) return true;
            if (emp.getEmployeeCode() != null && emp.getEmployeeCode().toLowerCase(Locale.ROOT).contains(q)) return true;
            String dept = scopeHelper.resolveDepartmentName(emp);
            if (dept != null && dept.toLowerCase(Locale.ROOT).contains(q)) return true;
            String branch = scopeHelper.resolveBranchName(emp);
            if (branch != null && branch.toLowerCase(Locale.ROOT).contains(q)) return true;
        }
        if (leave.getLeaveType() != null && leave.getLeaveType().getName() != null
                && leave.getLeaveType().getName().toLowerCase(Locale.ROOT).contains(q)) {
            return true;
        }
        return leave.getReason() != null && leave.getReason().toLowerCase(Locale.ROOT).contains(q);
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