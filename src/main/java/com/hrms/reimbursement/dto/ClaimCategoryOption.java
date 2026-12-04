package com.hrms.reimbursement.dto;

import com.hrms.reimbursement.domain.ClaimCategory;

/** One entry of the "Category" dropdown. Send `value` back in saveClaimDraft. */
public record ClaimCategoryOption(ClaimCategory value, String label) {
}
