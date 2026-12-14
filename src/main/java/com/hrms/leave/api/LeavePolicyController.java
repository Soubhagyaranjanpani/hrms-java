package com.hrms.leave.api;

import com.hrms.common.dto.response.ApiResponse;
import com.hrms.leave.application.ActivateLeavePolicyUseCase;
import com.hrms.leave.application.CreateLeavePolicyUseCase;
import com.hrms.leave.application.GetAllLeavePoliciesUseCase;
import com.hrms.leave.application.SetLeaveBalanceUseCase;
import com.hrms.leave.application.UpdateLeavePolicyUseCase;
import com.hrms.leave.domain.LeavePolicy;
import com.hrms.leave.dto.EmployeeLeaveBalanceSummaryResponse;
import com.hrms.leave.dto.LeavePolicyRequest;
import com.hrms.leave.dto.SetLeaveBalanceRequest;
import com.hrms.leave.dto.SetLeaveBalanceResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/leave-policy")
@RequiredArgsConstructor
@PreAuthorize("hasAnyAuthority('ROLE_HR','HR','ROLE_Hr','Hr',' ROLE_HRMANAGER','HRMANAGER')")
public class LeavePolicyController {

    private final CreateLeavePolicyUseCase createUseCase;
    private final UpdateLeavePolicyUseCase updateUseCase;
    private final GetAllLeavePoliciesUseCase getAllLeavePoliciesUseCase;
    private final ActivateLeavePolicyUseCase activateUseCase;
    private final SetLeaveBalanceUseCase setLeaveBalanceUseCase;

    @PostMapping
    public ResponseEntity<ApiResponse<String>> create(
            @RequestBody LeavePolicyRequest request) {
        return ResponseEntity.ok(createUseCase.execute(request));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<String>> update(
            @PathVariable("id") Long id,
            @RequestBody LeavePolicyRequest request) {
        return ResponseEntity.ok(updateUseCase.execute(id, request));
    }

    @PatchMapping("/{id}/activate")
    public ApiResponse<String> activate(@PathVariable("id") Long id) {
        return activateUseCase.execute(id);
    }

    @GetMapping("/policies")
    public ApiResponse<List<LeavePolicy>> getAllPolicies(
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "false") boolean activeOnly) {
        return getAllLeavePoliciesUseCase.execute(activeOnly);
    }

    @PostMapping("/set-balances")
    public ResponseEntity<ApiResponse<SetLeaveBalanceResponse>> setLeaveBalances(
            @RequestBody SetLeaveBalanceRequest request,
            Principal principal) {
        return ResponseEntity.ok(setLeaveBalanceUseCase.execute(request, principal));
    }

    @GetMapping("/balance-employees")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getDepartmentEmployeesForBalance(
            Principal principal) {
        return ResponseEntity.ok(
                com.hrms.common.utils.ResponseUtils.createSuccessResponse(
                        setLeaveBalanceUseCase.getDepartmentEmployees(principal),
                        new com.fasterxml.jackson.core.type.TypeReference<>() {}
                )
        );
    }

    @GetMapping("/department-balances")
    public ResponseEntity<ApiResponse<List<EmployeeLeaveBalanceSummaryResponse>>> getDepartmentBalances(
            @RequestParam(required = false) Integer year,
            Principal principal) {
        return ResponseEntity.ok(
                com.hrms.common.utils.ResponseUtils.createSuccessResponse(
                        setLeaveBalanceUseCase.getDepartmentBalances(principal, year),
                        new com.fasterxml.jackson.core.type.TypeReference<>() {}
                )
        );
    }
}