package com.hrms.reimbursement.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.hrms.common.dto.response.ApiResponse;
import com.hrms.common.utils.ResponseUtils;
import com.hrms.reimbursement.application.ReimbursementPayrollSyncService;
import com.hrms.reimbursement.dto.PayrollSyncResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Separate from ReimbursementController on purpose - this is a payroll-run action,
 * not a claim CRUD/approval action, even though it reads reimbursement data.
 */
@RestController
@RequestMapping("/api/payouts")
@RequiredArgsConstructor
public class PayrollSyncController {

    private final ReimbursementPayrollSyncService syncService;

    /**
     * Run once per payroll cycle, after approving the claims you want paid through payroll.
     * Credits each employee's PayrollRecord.otherEarnings for payoutYearMonth and marks
     * every included claim PAID, in one transaction.
     */
    @PostMapping("/payroll-run")
    @PreAuthorize("hasRole('HR') or hasRole('Admin') or hasRole('FINANCE')")
    public ApiResponse<PayrollSyncResponse> payrollRun(@RequestParam String payoutYearMonth) {
        return ResponseUtils.createSuccessResponse(syncService.sync(payoutYearMonth), new TypeReference<>() {});
    }
}