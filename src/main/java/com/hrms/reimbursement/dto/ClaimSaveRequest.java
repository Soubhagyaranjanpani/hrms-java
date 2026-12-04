package com.hrms.reimbursement.dto;

import com.hrms.reimbursement.domain.ClaimCategory;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/** Body of saveClaimDraft and updateClaimDraft. The claim always belongs to the logged-in employee. */
@Getter
@Setter
public class ClaimSaveRequest {

    @NotNull(message = "Category is required")
    private ClaimCategory category;

    /** Optional: the project the expense belongs to. */
    @Size(max = 50, message = "Project must be at most 50 characters")
    private String project;

    @NotNull(message = "Total amount is required")
    @DecimalMin(value = "0.01", message = "Total amount must be greater than 0")
    @Digits(integer = 10, fraction = 2, message = "Total amount can have at most 10 digits and 2 decimals")
    private BigDecimal totalAmount;
}
