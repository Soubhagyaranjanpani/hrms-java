package com.hrms.leave.application;

import com.hrms.common.dto.response.ApiResponse;
import com.hrms.common.utils.ResponseUtils;
import com.hrms.leave.domain.LeavePolicy;
import com.hrms.leave.domain.enums.LeaveAllocationMethod;
import com.hrms.leave.dto.LeavePolicyRequest;
import com.hrms.leave.infrastructure.LeavePolicyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class UpdateLeavePolicyUseCase {

    private final LeavePolicyRepository policyRepo;

    @Transactional
    public ApiResponse<String> execute(Long id, LeavePolicyRequest request) {

        LeavePolicy policy = policyRepo.findById(id).orElse(null);

        if (policy == null) {
            return ResponseUtils.createFailureResponse(null, null, "Policy not found", 404);
        }

        if (request.getAllocationMethod() != null) {
            LeaveAllocationMethod method = request.getAllocationMethod();
            boolean monthly = method == LeaveAllocationMethod.MONTHLY_ACCRUAL;
            if (monthly && (request.getAccrualPerMonth() == null || request.getAccrualPerMonth() <= 0)) {
                return ResponseUtils.createFailureResponse(
                        null, null, "Monthly accrual must be greater than zero", 400);
            }
            policy.setAllocationMethod(method);
            policy.setAccrualEnabled(monthly);
            policy.setAccrualPerMonth(monthly ? request.getAccrualPerMonth() : 0);
        } else {
            if (request.getAccrualEnabled() != null) {
                policy.setAccrualEnabled(request.getAccrualEnabled());
            }
            if (request.getAccrualPerMonth() != null) {
                policy.setAccrualPerMonth(request.getAccrualPerMonth());
            }
        }

        if (request.getCarryForwardAllowed() != null) {
            policy.setCarryForwardAllowed(request.getCarryForwardAllowed());
        }
        if (request.getMaxCarryForwardDays() != null
                || Boolean.FALSE.equals(request.getCarryForwardAllowed())
                || request.getLeaveTypeId() != null) {
            policy.setMaxCarryForwardDays(
                    Boolean.FALSE.equals(policy.getCarryForwardAllowed()) ? null : request.getMaxCarryForwardDays());
        }
        if (request.getExpiryType() != null) {
            policy.setExpiryType(request.getExpiryType());
        }
        if (request.getRequiresApproval() != null) {
            policy.setRequiresApproval(request.getRequiresApproval());
        }
        if (request.getMaxApprovalLevels() != null) {
            policy.setMaxApprovalLevels(request.getMaxApprovalLevels());
        }
        if (request.getSandwichPolicyEnabled() != null) {
            policy.setSandwichPolicyEnabled(request.getSandwichPolicyEnabled());
        }
        if (request.getHolidayIncludedInLeave() != null) {
            policy.setHolidayIncludedInLeave(request.getHolidayIncludedInLeave());
        }
        if (request.getWeekendIncludedInLeave() != null) {
            policy.setWeekendIncludedInLeave(request.getWeekendIncludedInLeave());
        }
        if (request.getAllowHalfDay() != null) {
            policy.setAllowHalfDay(request.getAllowHalfDay());
        }
        if (request.getAllowBackdatedLeave() != null) {
            policy.setAllowBackdatedLeave(request.getAllowBackdatedLeave());
        }
        if (request.getMaxLeaveDaysPerRequest() != null || request.getLeaveTypeId() != null) {
            policy.setMaxLeaveDaysPerRequest(request.getMaxLeaveDaysPerRequest());
        }
        if (request.getDocumentRequired() != null) {
            policy.setDocumentRequired(request.getDocumentRequired());
        }

        if (Boolean.TRUE.equals(request.getIsActive())) {
            if (!Boolean.TRUE.equals(policy.getLeaveType().getIsActive())) {
                return ResponseUtils.createFailureResponse(
                        null, null, "Activate the leave type first", 409);
            }
            if (policy.getAllocationMethod() == null) {
                return ResponseUtils.createFailureResponse(
                        null, null, "Allocation method is required before activating policy", 400);
            }
            policyRepo.deactivateOtherPolicies(policy.getLeaveType().getId(), id);
            policy.setIsActive(true);
        } else if (Boolean.FALSE.equals(request.getIsActive())) {
            policy.setIsActive(false);
        }

        policyRepo.save(policy);

        return ResponseUtils.createSuccessResponse("Leave policy updated", null);
    }
}
