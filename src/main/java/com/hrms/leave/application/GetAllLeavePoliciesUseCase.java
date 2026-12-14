package com.hrms.leave.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.hrms.common.dto.response.ApiResponse;
import com.hrms.common.utils.ResponseUtils;
import com.hrms.leave.domain.LeavePolicy;
import com.hrms.leave.infrastructure.LeavePolicyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;

@Service
@RequiredArgsConstructor
public class GetAllLeavePoliciesUseCase {

    private final LeavePolicyRepository leavePolicyRepository;

    public ApiResponse<List<LeavePolicy>> execute() {
        return execute(false);
    }

    public ApiResponse<List<LeavePolicy>> execute(boolean activeOnly) {

        List<LeavePolicy> policies = activeOnly
                ? leavePolicyRepository.findByIsActiveTrue()
                : leavePolicyRepository.findAll().stream()
                    .sorted(Comparator
                            .comparing((LeavePolicy p) -> Boolean.TRUE.equals(p.getIsActive()) ? 0 : 1)
                            .thenComparing(LeavePolicy::getId, Comparator.nullsLast(Comparator.reverseOrder())))
                    .toList();

        return ResponseUtils.createSuccessResponse(
                policies,
                new TypeReference<>() {}
        );
    }
}
