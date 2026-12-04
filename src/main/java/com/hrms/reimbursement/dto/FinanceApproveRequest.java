package com.hrms.reimbursement.dto;

import com.hrms.reimbursement.domain.ClaimPayoutMode;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/** Body of POST /claims/{claimId}/finance-approve. Finance decides here how the claim will be paid. */
@Getter
@Setter
public class FinanceApproveRequest {

    @NotNull(message = "payoutMode is required (PAYROLL or BANK_TRANSFER)")
    private ClaimPayoutMode payoutMode;

    @Size(max = 500, message = "Remarks must be at most 500 characters")
    private String remarks;
}