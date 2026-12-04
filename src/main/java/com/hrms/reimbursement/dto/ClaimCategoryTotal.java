package com.hrms.reimbursement.dto;

import com.hrms.reimbursement.domain.ClaimCategory;

import java.math.BigDecimal;

/** Number of submitted claims and their claimed amount in one category. */
public record ClaimCategoryTotal(ClaimCategory category, String categoryLabel, long count, BigDecimal amount) {
}