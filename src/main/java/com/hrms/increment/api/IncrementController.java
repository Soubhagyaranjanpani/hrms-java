package com.hrms.increment.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.hrms.common.dto.response.ApiResponse;
import com.hrms.common.utils.ResponseUtils;
import com.hrms.increment.application.IncrementService;
import com.hrms.increment.domain.IncrementProposalStatus;
import com.hrms.increment.dto.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/increments")
@RequiredArgsConstructor
@PreAuthorize("hasRole('HR') or hasRole('Admin')")
public class IncrementController {

    private final IncrementService incrementService;

    @PostMapping("/cycles")
    public ApiResponse<IncrementCycleResponse> createCycle(@RequestBody CreateIncrementCycleRequest req) {
        return ResponseUtils.createSuccessResponse(incrementService.createCycle(req), new TypeReference<>() {});
    }

    @PostMapping("/cycles/{cycleId}/generate")
    public ApiResponse<List<IncrementProposalResponse>> generate(
            @PathVariable Long cycleId, @RequestBody GenerateProposalsRequest req) {
        return ResponseUtils.createSuccessResponse(
                incrementService.generateProposals(cycleId, req), new TypeReference<>() {});
    }

    @GetMapping("/cycles/{cycleId}/proposals")
    public ApiResponse<List<IncrementProposalResponse>> listByCycle(
            @PathVariable Long cycleId, @RequestParam(required = false) IncrementProposalStatus status) {
        return ResponseUtils.createSuccessResponse(
                incrementService.listByCycle(cycleId, status), new TypeReference<>() {});
    }

    @PutMapping("/proposals/{id}")
    public ApiResponse<IncrementProposalResponse> updateProposal(
            @PathVariable Long id, @RequestBody UpdateProposalRequest req) {
        return ResponseUtils.createSuccessResponse(incrementService.updateProposal(id, req), new TypeReference<>() {});
    }

    @PutMapping("/proposals/{id}/approve")
    public ApiResponse<IncrementProposalResponse> approve(
            @PathVariable Long id, @RequestBody(required = false) ProposalActionRequest req) {
        String remarks = req != null ? req.getRemarks() : null;
        return ResponseUtils.createSuccessResponse(incrementService.approveProposal(id, remarks), new TypeReference<>() {});
    }

    @PutMapping("/proposals/{id}/reject")
    public ApiResponse<IncrementProposalResponse> reject(
            @PathVariable Long id, @RequestBody ProposalActionRequest req) {
        return ResponseUtils.createSuccessResponse(incrementService.rejectProposal(id, req.getRemarks()), new TypeReference<>() {});
    }

    @PostMapping("/proposals/{id}/apply")
    public ApiResponse<IncrementProposalResponse> apply(@PathVariable Long id) {
        return ResponseUtils.createSuccessResponse(incrementService.applyProposal(id), new TypeReference<>() {});
    }

    @PostMapping("/cycles/{cycleId}/apply-all")
    public ApiResponse<List<IncrementProposalResponse>> applyAll(@PathVariable Long cycleId) {
        return ResponseUtils.createSuccessResponse(incrementService.applyAllApproved(cycleId), new TypeReference<>() {});
    }

    @GetMapping("/employee/{employeeId}")
    public ApiResponse<List<IncrementProposalResponse>> byEmployee(@PathVariable Long employeeId) {
        return ResponseUtils.createSuccessResponse(incrementService.getByEmployee(employeeId), new TypeReference<>() {});
    }

    // The only employee-facing endpoint in this controller - overrides the class-level HR/Admin restriction.
    @GetMapping("/my")
    @PreAuthorize("permitAll()")
    public ApiResponse<List<IncrementProposalResponse>> my() {
        return ResponseUtils.createSuccessResponse(incrementService.getMyIncrements(), new TypeReference<>() {});
    }
}
