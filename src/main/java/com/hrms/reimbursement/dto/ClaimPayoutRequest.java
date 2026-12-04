package com.hrms.reimbursement.dto;

import com.hrms.reimbursement.domain.ClaimPayoutMode;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

/** Body of POST /claims/{claimId}/payout. Everything is optional. */
@Getter
@Setter
public class ClaimPayoutRequest {

    /** Leave empty to use the mode Finance chose at finance-approve. */
    private ClaimPayoutMode payoutMode;

    /** yyyy-MM-dd. Today when left empty. */
    private LocalDate payoutDate;

    /** For example a bank reference. Kept in the claim's history. */
    @Size(max = 500, message = "Remarks must be at most 500 characters")
    private String remarks;
}