package com.hrms.leave.application;

import com.hrms.employee.domain.Employee;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.LeaveApprovalHistory;
import com.hrms.leave.domain.LeaveBalance;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.dto.LeaveResponse;
import com.hrms.leave.infrastructure.LeaveApprovalHistoryRepository;
import com.hrms.leave.infrastructure.LeaveBalanceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.Year;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class LeaveResponseMapper {

    private final LeaveScopeHelper scopeHelper;
    private final LeaveApprovalHistoryRepository historyRepo;
    private final LeaveBalanceRepository balanceRepo;

    public List<LeaveResponse> toResponseList(List<Leave> leaves, Employee viewer) {
        if (leaves == null || leaves.isEmpty()) {
            return List.of();
        }

        Map<Long, LocalDateTime> lastDecisionMap = new HashMap<>();
        List<LeaveApprovalHistory> histories = historyRepo.findByLeaveIn(leaves);
        if (histories != null) {
            for (LeaveApprovalHistory h : histories) {
                if (h == null || h.getLeave() == null || h.getLeave().getId() == null || h.getActionAt() == null) {
                    continue;
                }
                Long leaveId = h.getLeave().getId();
                lastDecisionMap.merge(leaveId, h.getActionAt(),
                        (existing, incoming) -> incoming.isAfter(existing) ? incoming : existing);
            }
        }

        Map<String, Double> balanceCache = new HashMap<>();
        return leaves.stream()
                .map(leave -> toResponse(leave, viewer, lastDecisionMap, balanceCache))
                .toList();
    }

    public LeaveResponse toResponse(Leave leave, Employee viewer) {
        if (leave == null) {
            return null;
        }
        return toResponseList(List.of(leave), viewer).get(0);
    }

    private LeaveResponse toResponse(
            Leave leave,
            Employee viewer,
            Map<Long, LocalDateTime> lastDecisionMap,
            Map<String, Double> balanceCache) {
        LeaveResponse res = new LeaveResponse();
        res.setLeaveId(leave.getId());
        res.setStartDate(leave.getStartDate());
        res.setEndDate(leave.getEndDate());
        res.setTotalDays(leave.getTotalDays());
        res.setStatus(leave.getStatus());
        res.setIsHalfDay(leave.getIsHalfDay());
        res.setHalfDaySession(leave.getHalfDaySession());
        res.setReason(leave.getReason());
        res.setRejectionReason(leave.getRejectionReason());
        res.setAppliedOn(leave.getCreatedAt());
        res.setLastDecisionOn(leave.getId() != null ? lastDecisionMap.get(leave.getId()) : null);
        res.setCurrentApprovalLevel(leave.getCurrentApprovalLevel());

        Employee emp = leave.getEmployee();
        if (emp != null) {
            res.setEmployeeId(emp.getId());
            res.setEmployeeName(emp.getFullName());
            res.setEmployeeCode(emp.getEmployeeCode());
            res.setDepartmentId(scopeHelper.resolveDepartmentId(emp));
            res.setDepartmentName(scopeHelper.resolveDepartmentName(emp));
            res.setBranchId(scopeHelper.resolveBranchId(emp));
            res.setBranchName(scopeHelper.resolveBranchName(emp));
        }

        if (leave.getLeaveType() != null) {
            res.setLeaveTypeId(leave.getLeaveType().getId());
            res.setLeaveType(leave.getLeaveType().getName());
        }

        Employee effectiveApprover = resolveEffectiveApprover(leave);
        if (leave.getCurrentApprover() != null) {
            res.setCurrentApproverId(leave.getCurrentApprover().getId());
            res.setCurrentApproverName(leave.getCurrentApprover().getFullName());
        } else if (effectiveApprover != null) {
            res.setCurrentApproverId(effectiveApprover.getId());
            res.setCurrentApproverName(effectiveApprover.getFullName());
        }

        res.setRemainingBalance(resolveRemainingBalance(leave, balanceCache));
        res.setCanAct(canActOnLeave(leave, viewer, effectiveApprover));
        return res;
    }

    private Employee resolveEffectiveApprover(Leave leave) {
        if (leave.getCurrentApprover() != null) {
            return leave.getCurrentApprover();
        }
        if (leave.getStatus() == LeaveStatus.PENDING && leave.getEmployee() != null) {
            Employee manager = leave.getEmployee().getManager();
            if (manager != null
                    && !Boolean.TRUE.equals(manager.getIsDeleted())
                    && !Boolean.FALSE.equals(manager.getIsActive())) {
                return manager;
            }
        }
        return null;
    }

    private boolean canActOnLeave(Leave leave, Employee viewer, Employee effectiveApprover) {
        if (viewer == null || effectiveApprover == null || scopeHelper.isAdmin(viewer)) {
            return false;
        }
        if (leave.getStatus() != LeaveStatus.PENDING && leave.getStatus() != LeaveStatus.PENDING_L2) {
            return false;
        }
        if (leave.getEmployee() != null && scopeHelper.isSameEmployee(viewer, leave.getEmployee())) {
            return false;
        }
        return scopeHelper.isSameEmployee(viewer, effectiveApprover);
    }

    private Double resolveRemainingBalance(Leave leave, Map<String, Double> balanceCache) {
        if (leave.getEmployee() == null || leave.getLeaveType() == null
                || leave.getEmployee().getId() == null || leave.getLeaveType().getId() == null) {
            return null;
        }
        int year = leave.getStartDate() != null ? leave.getStartDate().getYear() : Year.now().getValue();
        String key = leave.getEmployee().getId() + ":" + leave.getLeaveType().getId() + ":" + year;
        if (balanceCache.containsKey(key)) {
            return balanceCache.get(key);
        }
        Double remaining = balanceRepo
                .findByEmployeeAndLeaveTypeAndYear(leave.getEmployee(), leave.getLeaveType(), year)
                .map(LeaveBalance::getRemaining)
                .orElse(null);
        balanceCache.put(key, remaining);
        return remaining;
    }
}
