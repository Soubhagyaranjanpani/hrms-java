package com.hrms.fnf.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.hrms.common.dto.response.ApiResponse;
import com.hrms.common.utils.ResponseUtils;
import com.hrms.fnf.application.FullAndFinalSettlementService;
import com.hrms.fnf.domain.FnfStatus;
import com.hrms.fnf.dto.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/fnf")
@RequiredArgsConstructor
@PreAuthorize("hasRole('HR') or hasRole('Admin')")
public class FullAndFinalSettlementController {

    private final FullAndFinalSettlementService fnfService;

    @PostMapping("/initiate")
    public ApiResponse<FullAndFinalSettlementResponse> initiate(@RequestBody InitiateFnfRequest req) {
        return ResponseUtils.createSuccessResponse(fnfService.initiate(req), new TypeReference<>() {});
    }

    @PutMapping("/{id}/approve")
    public ApiResponse<FullAndFinalSettlementResponse> approve(
            @PathVariable Long id, @RequestBody(required = false) FnfActionRequest req) {
        String remarks = req != null ? req.getRemarks() : null;
        return ResponseUtils.createSuccessResponse(fnfService.approve(id, remarks), new TypeReference<>() {});
    }

    @PutMapping("/{id}/reject")
    public ApiResponse<FullAndFinalSettlementResponse> reject(@PathVariable Long id, @RequestBody FnfActionRequest req) {
        return ResponseUtils.createSuccessResponse(fnfService.reject(id, req.getRemarks()), new TypeReference<>() {});
    }

    @PutMapping("/{id}/mark-paid")
    @PreAuthorize("hasRole('HR') or hasRole('Admin') or hasRole('FINANCE')")
    public ApiResponse<FullAndFinalSettlementResponse> markPaid(@PathVariable Long id, @RequestBody FnfMarkPaidRequest req) {
        return ResponseUtils.createSuccessResponse(fnfService.markPaid(id, req.getPayoutYearMonth()), new TypeReference<>() {});
    }

    @GetMapping("/employee/{employeeId}")
    public ApiResponse<List<FullAndFinalSettlementResponse>> byEmployee(@PathVariable Long employeeId) {
        return ResponseUtils.createSuccessResponse(fnfService.getByEmployee(employeeId), new TypeReference<>() {});
    }

    @GetMapping("/my")
    @PreAuthorize("permitAll()")
    public ApiResponse<List<FullAndFinalSettlementResponse>> my() {
        return ResponseUtils.createSuccessResponse(fnfService.getMySettlements(), new TypeReference<>() {});
    }

    @GetMapping
    public ApiResponse<List<FullAndFinalSettlementResponse>> list(@RequestParam(required = false) FnfStatus status) {
        return ResponseUtils.createSuccessResponse(fnfService.list(status), new TypeReference<>() {});
    }
}
