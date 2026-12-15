package com.hrms.bonus.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.hrms.bonus.application.BonusService;
import com.hrms.bonus.domain.BonusStatus;
import com.hrms.bonus.dto.*;
import com.hrms.common.dto.response.ApiResponse;
import com.hrms.common.utils.ResponseUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/bonus")
@RequiredArgsConstructor
public class BonusController {

    private final BonusService bonusService;

    // HR runs this once per financial year (optionally per-employee for a correction).
    @PostMapping("/calculate")
    @PreAuthorize("hasRole('HR') or hasRole('Admin')")
    public ApiResponse<List<BonusRecordResponse>> calculate(@RequestBody BonusCalculateRequest req) {
        return ResponseUtils.createSuccessResponse(bonusService.calculate(req), new TypeReference<>() {});
    }

    @PutMapping("/{id}/approve")
    @PreAuthorize("hasRole('HR') or hasRole('Admin')")
    public ApiResponse<BonusRecordResponse> approve(@PathVariable Long id, @RequestBody(required = false) BonusActionRequest req) {
        String remarks = req != null ? req.getRemarks() : null;
        return ResponseUtils.createSuccessResponse(bonusService.approve(id, remarks), new TypeReference<>() {});
    }

    @PutMapping("/{id}/reject")
    @PreAuthorize("hasRole('HR') or hasRole('Admin')")
    public ApiResponse<BonusRecordResponse> reject(@PathVariable Long id, @RequestBody BonusActionRequest req) {
        return ResponseUtils.createSuccessResponse(bonusService.reject(id, req.getRemarks()), new TypeReference<>() {});
    }

    @PutMapping("/{id}/mark-paid")
    @PreAuthorize("hasRole('HR') or hasRole('Admin') or hasRole('FINANCE')")
    public ApiResponse<BonusRecordResponse> markPaid(@PathVariable Long id, @RequestBody BonusMarkPaidRequest req) {
        return ResponseUtils.createSuccessResponse(
                bonusService.markPaid(id, req.getPayoutYearMonth()), new TypeReference<>() {});
    }

    // Employee's own bonus history — "employee bonus view" from the frontend spec.
    @GetMapping("/my")
    public ApiResponse<List<BonusRecordResponse>> myBonuses() {
        return ResponseUtils.createSuccessResponse(bonusService.getMyBonuses(), new TypeReference<>() {});
    }

    @GetMapping("/employee/{employeeId}")
    @PreAuthorize("hasRole('HR') or hasRole('Admin')")
    public ApiResponse<List<BonusRecordResponse>> byEmployee(@PathVariable Long employeeId) {
        return ResponseUtils.createSuccessResponse(bonusService.getByEmployee(employeeId), new TypeReference<>() {});
    }

    @GetMapping
    @PreAuthorize("hasRole('HR') or hasRole('Admin')")
    public ApiResponse<List<BonusRecordResponse>> list(
            @RequestParam(required = false) String financialYear,
            @RequestParam(required = false) BonusStatus status) {
        return ResponseUtils.createSuccessResponse(bonusService.list(financialYear, status), new TypeReference<>() {});
    }
}