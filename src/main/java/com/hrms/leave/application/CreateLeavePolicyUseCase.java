package com.hrms.leave.application;

import com.hrms.common.dto.response.ApiResponse;
import com.hrms.common.utils.ResponseUtils;
import com.hrms.leave.domain.LeavePolicy;
import com.hrms.leave.domain.LeaveType;
import com.hrms.leave.domain.enums.LeaveAllocationMethod;
import com.hrms.leave.dto.LeavePolicyRequest;
import com.hrms.leave.infrastructure.LeavePolicyRepository;
import com.hrms.leave.infrastructure.LeaveTypeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CreateLeavePolicyUseCase {

    private final LeavePolicyRepository policyRepo;
    private final LeaveTypeRepository leaveTypeRepo;

    @Transactional
    public ApiResponse<String> execute(LeavePolicyRequest request) {
        if (request.getLeaveTypeId() == null) {
            return ResponseUtils.createFailureResponse(
                    null, null, "Leave type is required", 400);
        }

        LeaveType leaveType = leaveTypeRepo.findById(request.getLeaveTypeId())
                .orElse(null);

        if (leaveType == null) {
            return ResponseUtils.createFailureResponse(
                    null, null, "Leave type not found", 404);
        }

        LeaveAllocationMethod allocationMethod = request.getAllocationMethod();
        if (allocationMethod == null) {
            return ResponseUtils.createFailureResponse(
                    null, null, "Allocation method is required", 400);
        }

        boolean monthlyAccrual =
                allocationMethod == LeaveAllocationMethod.MONTHLY_ACCRUAL;
        Integer monthlyCredit = request.getAccrualPerMonth();

        if (monthlyAccrual && (monthlyCredit == null || monthlyCredit <= 0)) {
            return ResponseUtils.createFailureResponse(
                    null, null, "Monthly accrual must be greater than zero", 400);
        }

        LeavePolicy policy = new LeavePolicy();
        policy.setLeaveType(leaveType);
        policy.setAllocationMethod(allocationMethod);
        policy.setAccrualEnabled(monthlyAccrual);
        policy.setAccrualPerMonth(monthlyAccrual ? monthlyCredit : 0);

        policy.setCarryForwardAllowed(
                Boolean.TRUE.equals(request.getCarryForwardAllowed()));
        policy.setMaxCarryForwardDays(request.getMaxCarryForwardDays());
        policy.setExpiryType(request.getExpiryType());

        policy.setRequiresApproval(true);
        policy.setMaxApprovalLevels(2);

        policy.setSandwichPolicyEnabled(
                Boolean.TRUE.equals(request.getSandwichPolicyEnabled()));
        policy.setHolidayIncludedInLeave(
                Boolean.TRUE.equals(request.getHolidayIncludedInLeave()));
        policy.setWeekendIncludedInLeave(
                Boolean.TRUE.equals(request.getWeekendIncludedInLeave()));
        policy.setAllowHalfDay(Boolean.TRUE.equals(request.getAllowHalfDay()));
        policy.setAllowBackdatedLeave(
                Boolean.TRUE.equals(request.getAllowBackdatedLeave()));

        policy.setMaxLeaveDaysPerRequest(request.getMaxLeaveDaysPerRequest());
        policy.setDocumentRequired(
                Boolean.TRUE.equals(request.getDocumentRequired()));
        policy.setIsActive(false);

        LeavePolicy savedPolicy = policyRepo.save(policy);

        return ResponseUtils.createSuccessResponse(
                savedPolicy.getId().toString(), null, "Leave policy draft created");
    }
}