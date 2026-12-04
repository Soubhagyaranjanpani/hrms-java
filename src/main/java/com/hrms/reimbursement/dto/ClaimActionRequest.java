package com.hrms.reimbursement.dto;

import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/**
 * Optional note on submitClaim and approveClaim. Required on rejectClaim (the reason).
 * On submitClaim use it to describe the expense: the claim table has no description column,
 * so the note is kept in the claim's history.
 */
@Getter
@Setter
public class ClaimActionRequest {

    @Size(max = 500, message = "Remarks must be at most 500 characters")
    private String remarks;
}
