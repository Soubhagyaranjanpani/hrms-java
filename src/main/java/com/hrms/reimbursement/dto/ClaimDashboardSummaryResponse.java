package com.hrms.reimbursement.dto;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Dashboard numbers. Admin, HR and Finance see every employee; everybody else sees only their own claims.
 * The optional date range filters on the claim's submitted_on date.
 * totalClaims / claimedAmount count submitted claims only: Draft and Cancelled claims are left out.
 */
@Getter
@Setter
public class ClaimDashboardSummaryResponse {
    /** true when the numbers cover every employee, false when only the logged-in employee's claims. */
    private boolean organisationWide;
    private LocalDate fromDate;
    private LocalDate toDate;

    private long totalClaims;
    private BigDecimal claimedAmount;
    /** Approved amount of Approved and Paid claims (sum of the approved amount of their lines). */
    private BigDecimal approvedAmount;
    private BigDecimal paidAmount;

    private long pendingClaims;
    private BigDecimal pendingAmount;

    /** All seven statuses, zeros included. */
    private List<ClaimStatusTotal> byStatus;
    /** Only categories that have claims. */
    private List<ClaimCategoryTotal> byCategory;
}