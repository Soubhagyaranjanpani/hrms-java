package com.hrms.leave.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.hrms.common.dto.response.ApiResponse;
import com.hrms.common.utils.ResponseUtils;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.LeaveBalance;
import com.hrms.leave.domain.LeavePolicy;
import com.hrms.leave.domain.LeaveType;
import com.hrms.leave.dto.EmployeeLeaveBalanceSummaryResponse;
import com.hrms.leave.dto.SetLeaveBalanceRequest;
import com.hrms.leave.dto.SetLeaveBalanceResponse;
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
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class SetLeaveBalanceUseCase {

    private final EmployeeRepository employeeRepo;
    private final LeaveTypeRepository leaveTypeRepo;
    private final LeavePolicyRepository policyRepo;
    private final LeaveBalanceRepository balanceRepo;
    private final LeaveScopeHelper scopeHelper;
    private final InitializeLeaveBalanceUseCase initializeLeaveBalanceUseCase;
    private final GetMyLeaveBalancesUseCase getMyLeaveBalancesUseCase;

    @Transactional
    public ApiResponse<SetLeaveBalanceResponse> execute(SetLeaveBalanceRequest request, Principal principal) {
        Employee hr = resolveHrViewer(principal);
        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Request body is required");
        }

        int targetYear = request.getYear() != null ? request.getYear() : Year.now().getValue();
        if (targetYear < 2000 || targetYear > 2100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Year must be between 2000 and 2100");
        }

        String mode = request.getMode() != null
                ? request.getMode().trim().toUpperCase(Locale.ROOT)
                : "JOINING_PRORATED";

        if (!List.of("JOINING_PRORATED", "POLICY", "CUSTOM").contains(mode)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Unsupported allocation mode: " + request.getMode());
        }

        if ("CUSTOM".equals(mode)) {
            if (request.getLeaveTypeId() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Leave type is required for custom balance");
            }
            if (request.getTotalAllocated() == null || request.getTotalAllocated() < 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Allocated days must be 0 or greater");
            }
        }

        if ("JOINING_PRORATED".equals(mode) && request.getYearlyLeaveDays() != null && request.getYearlyLeaveDays() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Yearly leave days must be 0 or greater");
        }

        if (request.getCarriedForward() != null && request.getCarriedForward() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Carried forward days must be 0 or greater");
        }

        List<Employee> targets = resolveTargetEmployees(hr, request.getEmployeeId());
        List<LeaveType> leaveTypes = resolveTargetLeaveTypes(request.getLeaveTypeId());
        boolean overwrite = Boolean.TRUE.equals(request.getOverwriteExisting());

        int createdCount = 0;
        int updatedCount = 0;
        int skippedCount = 0;

        for (Employee emp : targets) {
            if ("JOINING_PRORATED".equals(mode) && emp.getJoiningDate() == null) {
                if (request.getEmployeeId() != null) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "Joining date is missing for " + emp.getFullName());
                }
                skippedCount += leaveTypes.size();
                continue;
            }

            for (LeaveType lt : leaveTypes) {
                LeaveBalance existing = balanceRepo
                        .findByEmployeeAndLeaveTypeAndYear(emp, lt, targetYear)
                        .orElse(null);

                if (existing != null && !overwrite) {
                    skippedCount++;
                    continue;
                }

                double allocated = resolveAllocatedDays(mode, emp, lt, targetYear, request);
                double used = existing != null && existing.getUsed() != null ? existing.getUsed() : 0.0;
                double carriedForward = request.getCarriedForward() != null
                        ? LeaveScopeHelper.round2(request.getCarriedForward())
                        : (existing != null && existing.getCarriedForward() != null ? existing.getCarriedForward() : 0.0);
                double remaining = LeaveScopeHelper.round2(Math.max(0.0, allocated + carriedForward - used));

                LeaveBalance target = existing != null ? existing : new LeaveBalance();
                target.setEmployee(emp);
                target.setLeaveType(lt);
                target.setYear(targetYear);
                target.setTotalAllocated(allocated);
                target.setCarriedForward(carriedForward);
                target.setUsed(used);
                target.setRemaining(remaining);
                balanceRepo.save(target);

                if (existing == null) {
                    createdCount++;
                } else {
                    updatedCount++;
                }
            }
        }

        SetLeaveBalanceResponse body = SetLeaveBalanceResponse.builder()
                .year(targetYear)
                .employeesProcessed(targets.size())
                .createdCount(createdCount)
                .updatedCount(updatedCount)
                .skippedCount(skippedCount)
                .build();

        String message = String.format(
                "Leave balances processed for %d employee(s): %d created, %d updated, %d skipped",
                targets.size(), createdCount, updatedCount, skippedCount
        );
        return ResponseUtils.createSuccessResponse(body, new TypeReference<>() {}, message);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getDepartmentEmployees(Principal principal) {
        Employee hr = resolveHrViewer(principal);
        return getScopedEmployees(hr).stream()
                .map(this::toEmployeeDropdownMap)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<EmployeeLeaveBalanceSummaryResponse> getDepartmentBalances(Principal principal, Integer year) {
        Employee hr = resolveHrViewer(principal);
        int targetYear = year != null ? year : Year.now().getValue();
        if (targetYear < 2000 || targetYear > 2100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Year must be between 2000 and 2100");
        }
        return getScopedEmployees(hr).stream()
                .map(emp -> getMyLeaveBalancesUseCase.buildEmployeeSummary(emp, targetYear))
                .toList();
    }

    private double resolveAllocatedDays(
            String mode,
            Employee emp,
            LeaveType lt,
            int targetYear,
            SetLeaveBalanceRequest request) {
        if ("CUSTOM".equals(mode)) {
            return LeaveScopeHelper.round2(request.getTotalAllocated());
        }
        if ("JOINING_PRORATED".equals(mode)) {
            double yearly = request.getYearlyLeaveDays() != null
                    ? request.getYearlyLeaveDays()
                    : (lt.getMaxDaysPerYear() != null ? lt.getMaxDaysPerYear().doubleValue() : 0.0);
            return scopeHelper.calculateJoiningProrated(emp.getJoiningDate(), yearly, targetYear).proratedDays();
        }
        LeavePolicy policy = policyRepo.findByLeaveTypeAndIsActiveTrue(lt).orElse(null);
        if (policy == null) {
            return lt.getMaxDaysPerYear() != null ? lt.getMaxDaysPerYear().doubleValue() : 0.0;
        }
        return LeaveScopeHelper.round2(
                initializeLeaveBalanceUseCase.calculateOpeningAllocation(policy, lt, emp.getJoiningDate(), targetYear)
        );
    }

    private List<Employee> resolveTargetEmployees(Employee hr, Long employeeId) {
        if (employeeId != null) {
            Employee emp = employeeRepo.findByIdAndIsDeletedFalse(employeeId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found"));
            if (!scopeHelper.isEmployeeInHrScope(hr, emp) && !scopeHelper.isSameEmployee(hr, emp)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "Employee is outside your HR department/branch scope");
            }
            return List.of(emp);
        }
        return getScopedEmployees(hr);
    }

    private List<LeaveType> resolveTargetLeaveTypes(Long leaveTypeId) {
        if (leaveTypeId != null) {
            LeaveType lt = leaveTypeRepo.findById(leaveTypeId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Leave type not found"));
            if (!Boolean.TRUE.equals(lt.getIsActive())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selected leave type is inactive");
            }
            return List.of(lt);
        }
        return leaveTypeRepo.findByIsActiveTrue();
    }

    private List<Employee> getScopedEmployees(Employee hr) {
        return employeeRepo.findByIsActiveTrueAndIsDeletedFalse().stream()
                .filter(e -> scopeHelper.isEmployeeInHrScope(hr, e))
                .sorted(Comparator.comparing(Employee::getFullName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    private Map<String, Object> toEmployeeDropdownMap(Employee emp) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", emp.getId());
        map.put("name", emp.getFullName());
        map.put("employeeCode", emp.getEmployeeCode());
        map.put("email", emp.getEmail());
        map.put("phone", emp.getPhone());
        map.put("designationName", emp.getDesignation() != null ? emp.getDesignation().getName() : null);
        map.put("joiningDate", emp.getJoiningDate());
        map.put("departmentId", scopeHelper.resolveDepartmentId(emp));
        map.put("departmentName", scopeHelper.resolveDepartmentName(emp));
        map.put("branchId", scopeHelper.resolveBranchId(emp));
        map.put("branchName", scopeHelper.resolveBranchName(emp));
        map.put("reportingManagerName", emp.getManager() != null ? emp.getManager().getFullName() : null);
        return map;
    }

    private Employee resolveHrViewer(Principal principal) {
        if (principal == null || principal.getName() == null || principal.getName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        Employee viewer = employeeRepo.findByEmail(principal.getName())
                .filter(e -> !Boolean.TRUE.equals(e.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Employee not found"));
        if (!scopeHelper.isHr(viewer)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Only HR users can manage employee leave balances");
        }
        return viewer;
    }
}
