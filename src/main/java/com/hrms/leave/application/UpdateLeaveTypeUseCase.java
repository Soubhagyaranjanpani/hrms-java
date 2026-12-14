package com.hrms.leave.application;

import com.hrms.common.dto.response.ApiResponse;
import com.hrms.common.utils.ResponseUtils;
import com.hrms.leave.domain.LeaveType;
import com.hrms.leave.infrastructure.LeaveTypeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Locale;

@Service
@RequiredArgsConstructor
public class UpdateLeaveTypeUseCase {

    private final LeaveTypeRepository repo;

    public ApiResponse<String> execute(Long id, LeaveType request) {

        LeaveType type = repo.findById(id).orElse(null);

        if (type == null) {
            return ResponseUtils.createFailureResponse(null, null, "Leave type not found", 404);
        }

        String rawName = request != null && request.getName() != null ? request.getName().trim() : "";
        if (rawName.isEmpty()) {
            return ResponseUtils.createFailureResponse(null, null, "Leave type name is required", 400);
        }
        if (request.getMaxDaysPerYear() == null || request.getMaxDaysPerYear() < 1 || request.getMaxDaysPerYear() > 365) {
            return ResponseUtils.createFailureResponse(null, null, "Max days per year must be between 1 and 365", 400);
        }

        String normalized = rawName.toUpperCase(Locale.ROOT);
        if (repo.existsByNameIgnoreCaseAndIdNot(normalized, id)) {
            return ResponseUtils.createFailureResponse(null, null, "Leave type already exists", 400);
        }

        type.setMaxDaysPerYear(request.getMaxDaysPerYear());
        if (request.getIsActive() != null) {
            type.setIsActive(request.getIsActive());
        }
        type.setName(normalized);

        repo.save(type);

        return ResponseUtils.createSuccessResponse("Leave type updated", null);
    }
}
