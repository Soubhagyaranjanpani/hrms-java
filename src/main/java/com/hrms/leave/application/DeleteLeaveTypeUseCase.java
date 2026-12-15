package com.hrms.leave.application;

import com.hrms.common.dto.response.ApiResponse;
import com.hrms.common.utils.ResponseUtils;
import com.hrms.leave.domain.LeaveType;
import com.hrms.leave.infrastructure.LeaveApprovalConfigRepository;
import com.hrms.leave.infrastructure.LeaveBalanceRepository;
import com.hrms.leave.infrastructure.LeavePolicyRepository;
import com.hrms.leave.infrastructure.LeaveRepository;
import com.hrms.leave.infrastructure.LeaveTypeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class DeleteLeaveTypeUseCase {

    private final LeaveTypeRepository leaveTypeRepo;
    private final LeaveRepository leaveRepo;
    private final LeaveBalanceRepository balanceRepo;
    private final LeavePolicyRepository policyRepo;
    private final LeaveApprovalConfigRepository approvalConfigRepo;

    @Transactional
    public ApiResponse<String> execute(Long id) {
        if (id == null) {
            return ResponseUtils.createFailureResponse(null, null, "Leave type ID is required", 400);
        }

        LeaveType leaveType = leaveTypeRepo.findById(id).orElse(null);
        if (leaveType == null) {
            return ResponseUtils.createFailureResponse(null, null, "Leave type not found", 404);
        }

        if (leaveRepo.countByLeaveType_Id(id) > 0) {
            return ResponseUtils.createFailureResponse(
                    null, null, "Cannot delete leave type because leave requests already exist for it", 409);
        }

        if (balanceRepo.countByLeaveType_IdAndUsedGreaterThan(id, 0.0) > 0) {
            return ResponseUtils.createFailureResponse(
                    null, null, "Cannot delete leave type because employees have already used balances for it", 409);
        }

        approvalConfigRepo.deleteByLeaveType_Id(id);
        policyRepo.deleteByLeaveType_Id(id);
        balanceRepo.deleteByLeaveType_Id(id);
        leaveTypeRepo.delete(leaveType);

        return ResponseUtils.createSuccessResponse("Leave type deleted", null, "Leave type deleted");
    }
}
