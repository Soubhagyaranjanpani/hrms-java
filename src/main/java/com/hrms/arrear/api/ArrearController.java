package com.hrms.arrear.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.hrms.arrear.application.ArrearService;
import com.hrms.arrear.domain.ArrearStatus;
import com.hrms.arrear.dto.*;
import com.hrms.common.dto.response.ApiResponse;
import com.hrms.common.utils.ResponseUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/arrears")
@RequiredArgsConstructor
public class ArrearController {

    private final ArrearService arrearService;

    // HR triggers this per pay revision once its effective date has passed with no payroll catch-up yet.
    @PostMapping("/calculate")
    @PreAuthorize("hasRole('HR') or hasRole('Admin')")
    public ApiResponse<ArrearRecordResponse> calculate(@RequestBody ArrearCalculateRequest req) {
        return ResponseUtils.createSuccessResponse(arrearService.calculate(req), new TypeReference<>() {});
    }

    @PutMapping("/{id}/approve")
    @PreAuthorize("hasRole('HR') or hasRole('Admin')")
    public ApiResponse<ArrearRecordResponse> approve(@PathVariable Long id, @RequestBody(required = false) ArrearActionRequest req) {
        String remarks = req != null ? req.getRemarks() : null;
        return ResponseUtils.createSuccessResponse(arrearService.approve(id, remarks), new TypeReference<>() {});
    }

    @PutMapping("/{id}/reject")
    @PreAuthorize("hasRole('HR') or hasRole('Admin')")
    public ApiResponse<ArrearRecordResponse> reject(@PathVariable Long id, @RequestBody ArrearActionRequest req) {
        return ResponseUtils.createSuccessResponse(arrearService.reject(id, req.getRemarks()), new TypeReference<>() {});
    }

    @PutMapping("/{id}/mark-paid")
    @PreAuthorize("hasRole('HR') or hasRole('Admin') or hasRole('FINANCE')")
    public ApiResponse<ArrearRecordResponse> markPaid(@PathVariable Long id, @RequestBody ArrearMarkPaidRequest req) {
        return ResponseUtils.createSuccessResponse(
                arrearService.markPaid(id, req.getPayoutYearMonth()), new TypeReference<>() {});
    }

    @GetMapping("/my")
    public ApiResponse<List<ArrearRecordResponse>> myArrears() {
        return ResponseUtils.createSuccessResponse(arrearService.getMyArrears(), new TypeReference<>() {});
    }

    @GetMapping("/employee/{employeeId}")
    @PreAuthorize("hasRole('HR') or hasRole('Admin')")
    public ApiResponse<List<ArrearRecordResponse>> byEmployee(@PathVariable Long employeeId) {
        return ResponseUtils.createSuccessResponse(arrearService.getByEmployee(employeeId), new TypeReference<>() {});
    }

    @GetMapping
    @PreAuthorize("hasRole('HR') or hasRole('Admin')")
    public ApiResponse<List<ArrearRecordResponse>> list(@RequestParam(required = false) ArrearStatus status) {
        return ResponseUtils.createSuccessResponse(arrearService.list(status), new TypeReference<>() {});
    }
}