package com.hrms.leave.application;

import com.hrms.common.dto.response.ApiResponse;
import com.hrms.common.utils.ResponseUtils;
import com.hrms.leave.domain.LeavePolicy;
import com.hrms.leave.infrastructure.LeavePolicyRepository;
import com.hrms.leave.infrastructure.LeaveTypeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class ActivateLeavePolicyUseCase {

    private final LeavePolicyRepository policyRepo;
    private final LeaveTypeRepository leaveTypeRepo;

    @Transactional
    public ApiResponse<String> execute(Long policyId) {
        Long leaveTypeId = policyRepo.findLeaveTypeIdByPolicyId(policyId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Leave policy not found"));

        leaveTypeRepo.findByIdForUpdate(leaveTypeId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Leave type not found"));

        LeavePolicy policy = policyRepo.findById(policyId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Leave policy not found"));

        if (!Boolean.TRUE.equals(policy.getLeaveType().getIsActive())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Activate the leave type first");
        }

        if (policy.getAllocationMethod() == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Allocation method is required");
        }

        policyRepo.deactivateOtherPolicies(leaveTypeId, policyId);
        policy.setIsActive(true);

        return ResponseUtils.createSuccessResponse(
                policyId.toString(), null, "Leave policy activated");
    }
}