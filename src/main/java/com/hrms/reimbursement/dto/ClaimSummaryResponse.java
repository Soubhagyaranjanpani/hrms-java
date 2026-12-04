package com.hrms.reimbursement.dto;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.List;

/**
 * The logged-in employee's totals (the cards on top of "My Claims").
 * totalClaims / totalAmount count submitted claims only: Draft and Cancelled claims are left out.
 */
@Getter
@Setter
public class ClaimSummaryResponse {
    private long totalClaims;
    private BigDecimal totalAmount;
    /** Pending Manager + Pending Finance. */
    private BigDecimal pendingAmount;
    /** Approved, not yet paid. */
    private BigDecimal approvedAmount;
    private BigDecimal paidAmount;
    private BigDecimal rejectedAmount;
    /** All seven statuses, zeros included. */
    private List<ClaimStatusTotal> byStatus;
}
