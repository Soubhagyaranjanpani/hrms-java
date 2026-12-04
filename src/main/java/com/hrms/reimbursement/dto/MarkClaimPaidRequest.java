package com.hrms.reimbursement.dto;

import com.hrms.reimbursement.domain.ClaimPayoutMode;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

/** Body of markClaimPaid. */
@Getter
@Setter
public class MarkClaimPaidRequest {

    @NotNull(message = "Payout mode is required (PAYROLL or BANK_TRANSFER)")
    private ClaimPayoutMode payoutMode;

    /** yyyy-MM-dd. Today when left empty. */
    private LocalDate payoutDate;

    @Size(max = 500, message = "Remarks must be at most 500 characters")
    private String remarks;
}
