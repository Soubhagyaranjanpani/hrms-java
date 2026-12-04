package com.hrms.reimbursement.dto;

import com.hrms.reimbursement.domain.ClaimStatus;

import java.math.BigDecimal;

/** Number of claims and their total amount in one status. */
public record ClaimStatusTotal(ClaimStatus status, String statusLabel, long count, BigDecimal amount) {
}
