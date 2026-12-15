package com.hrms.leave.application;

import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.LeaveBalance;
import com.hrms.leave.domain.LeavePolicy;
import com.hrms.leave.domain.LeaveType;
import com.hrms.leave.dto.ApplicableLeavePolicyResponse;
import com.hrms.leave.dto.EmployeeLeaveBalanceSummaryResponse;
import com.hrms.leave.dto.LeaveBalanceResponse;
import com.hrms.leave.infrastructure.LeaveBalanceRepository;
import com.hrms.leave.infrastructure.LeavePolicyRepository;
import com.hrms.leave.infrastructure.LeaveTypeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.time.Year;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class GetMyLeaveBalancesUseCase {

    private final EmployeeRepository employeeRepo;
    private final LeaveBalanceRepository balanceRepo;
    private final LeaveTypeRepository leaveTypeRepo;
    private final LeavePolicyRepository policyRepo;
    private final LeaveScopeHelper scopeHelper;

    @Transactional(readOnly = true)
    public EmployeeLeaveBalanceSummaryResponse executeMyBalances(Principal principal, Integer year) {
        Employee emp = resolveViewer(principal);
        int targetYear = resolveYear(year);
        return buildEmployeeSummary(emp, targetYear);
    }

    @Transactional(readOnly = true)
    public EmployeeLeaveBalanceSummaryResponse executeForEmployee(
            Long employeeId, Principal principal, Integer year) {
        Employee viewer = resolveViewer(principal);
        Employee target = employeeRepo.findByIdAndIsDeletedFalse(employeeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found"));

        boolean allowed = scopeHelper.isSameEmployee(viewer, target)
                || scopeHelper.isAdmin(viewer)
                || scopeHelper.isDirectManager(viewer, target)
                || (scopeHelper.isHr(viewer) && scopeHelper.isEmployeeInHrScope(viewer, target));

        if (!allowed) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "You are not authorized to view this employee's leave balances");
        }

        return buildEmployeeSummary(target, resolveYear(year));
    }

    @Transactional(readOnly = true)
    public List<ApplicableLeavePolicyResponse> getApplicablePolicies() {
        Map<Long, LeavePolicy> activePolicyByType = activePolicyMap();
        return leaveTypeRepo.findAll().stream()
                .sorted(Comparator.comparing(LeaveType::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(lt -> {
                    LeavePolicy policy = activePolicyByType.get(lt.getId());
                    return ApplicableLeavePolicyResponse.builder()
                            .leaveTypeId(lt.getId())
                            .leaveTypeName(lt.getName())
                            .leaveTypeActive(Boolean.TRUE.equals(lt.getIsActive()))
                            .maxDaysPerYear(lt.getMaxDaysPerYear())
                            .hasActivePolicy(policy != null)
                            .policyId(policy != null ? policy.getId() : null)
                            .allocationMethod(policy != null ? policy.getAllocationMethod() : null)
                            .allowHalfDay(policy != null ? policy.getAllowHalfDay() : null)
                            .allowBackdatedLeave(policy != null ? policy.getAllowBackdatedLeave() : null)
                            .maxLeaveDaysPerRequest(policy != null ? policy.getMaxLeaveDaysPerRequest() : null)
                            .sandwichPolicyEnabled(policy != null ? policy.getSandwichPolicyEnabled() : null)
                            .holidayIncludedInLeave(policy != null ? policy.getHolidayIncludedInLeave() : null)
                            .weekendIncludedInLeave(policy != null ? policy.getWeekendIncludedInLeave() : null)
                            .documentRequired(policy != null ? policy.getDocumentRequired() : null)
                            .build();
                })
                .toList();
    }

    public EmployeeLeaveBalanceSummaryResponse buildEmployeeSummary(Employee emp, int targetYear) {
        List<LeaveBalance> savedBalances = balanceRepo.findByEmployeeAndYear(emp, targetYear);
        Map<Long, LeaveBalance> savedByType = new LinkedHashMap<>();
        if (savedBalances != null) {
            for (LeaveBalance lb : savedBalances) {
                if (lb != null && lb.getLeaveType() != null && lb.getLeaveType().getId() != null) {
                    savedByType.put(lb.getLeaveType().getId(), lb);
                }
            }
        }

        Map<Long, LeaveType> typeMap = new LinkedHashMap<>();
        for (LeaveType lt : leaveTypeRepo.findByIsActiveTrue()) {
            if (lt != null && lt.getId() != null) {
                typeMap.put(lt.getId(), lt);
            }
        }
        for (LeaveBalance lb : savedByType.values()) {
            typeMap.putIfAbsent(lb.getLeaveType().getId(), lb.getLeaveType());
        }

        Map<Long, LeavePolicy> activePolicies = activePolicyMap();
        List<LeaveBalanceResponse> balanceResponses = new ArrayList<>();

        for (LeaveType lt : typeMap.values()) {
            LeaveBalance saved = savedByType.get(lt.getId());
            LeavePolicy policy = activePolicies.get(lt.getId());

            Double autoCalc = null;
            Double monthsFromJoining = null;
            if (emp.getJoiningDate() != null && lt.getMaxDaysPerYear() != null && lt.getMaxDaysPerYear() > 0) {
                LeaveScopeHelper.ProratedCalculation calc =
                        scopeHelper.calculateJoiningProrated(emp.getJoiningDate(), lt.getMaxDaysPerYear(), targetYear);
                autoCalc = calc.proratedDays();
                monthsFromJoining = calc.effectiveMonths();
            }

            balanceResponses.add(LeaveBalanceResponse.builder()
                    .leaveTypeId(lt.getId())
                    .leaveTypeName(lt.getName())
                    .totalAllocated(saved != null && saved.getTotalAllocated() != null ? saved.getTotalAllocated() : 0.0)
                    .carriedForward(saved != null && saved.getCarriedForward() != null ? saved.getCarriedForward() : 0.0)
                    .used(saved != null && saved.getUsed() != null ? saved.getUsed() : 0.0)
                    .remaining(saved != null && saved.getRemaining() != null ? saved.getRemaining() : 0.0)
                    .year(targetYear)
                    .maxDaysPerYear(lt.getMaxDaysPerYear())
                    .hasActivePolicy(policy != null)
                    .allowHalfDay(policy != null ? policy.getAllowHalfDay() : null)
                    .allowBackdatedLeave(policy != null ? policy.getAllowBackdatedLeave() : null)
                    .maxLeaveDaysPerRequest(policy != null ? policy.getMaxLeaveDaysPerRequest() : null)
                    .documentRequired(policy != null ? policy.getDocumentRequired() : null)
                    .allocationMethod(policy != null ? policy.getAllocationMethod() : null)
                    .autoCalculatedFromJoining(autoCalc)
                    .monthsFromJoining(monthsFromJoining)
                    .balanceInitialized(saved != null)
                    .build());
        }

        Employee manager = emp.getManager();
        return EmployeeLeaveBalanceSummaryResponse.builder()
                .employeeId(emp.getId())
                .employeeName(emp.getFullName())
                .employeeCode(emp.getEmployeeCode())
                .email(emp.getEmail())
                .phone(emp.getPhone())
                .designationName(emp.getDesignation() != null ? emp.getDesignation().getName() : null)
                .joiningDate(emp.getJoiningDate())
                .departmentId(scopeHelper.resolveDepartmentId(emp))
                .departmentName(scopeHelper.resolveDepartmentName(emp))
                .branchId(scopeHelper.resolveBranchId(emp))
                .branchName(scopeHelper.resolveBranchName(emp))
                .reportingManagerId(manager != null ? manager.getId() : null)
                .reportingManagerName(manager != null ? manager.getFullName() : null)
                .year(targetYear)
                .balances(balanceResponses)
                .build();
    }

    private Map<Long, LeavePolicy> activePolicyMap() {
        Map<Long, LeavePolicy> map = new LinkedHashMap<>();
        for (LeavePolicy p : policyRepo.findByIsActiveTrue()) {
            if (p != null && p.getLeaveType() != null && p.getLeaveType().getId() != null) {
                map.putIfAbsent(p.getLeaveType().getId(), p);
            }
        }
        return map;
    }

    private int resolveYear(Integer year) {
        if (year == null) {
            return Year.now().getValue();
        }
        if (year < 2000 || year > 2100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Year must be between 2000 and 2100");
        }
        return year;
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
