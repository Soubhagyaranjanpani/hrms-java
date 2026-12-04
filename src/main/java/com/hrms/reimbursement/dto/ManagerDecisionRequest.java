package com.hrms.reimbursement.dto;

import com.hrms.reimbursement.domain.ManagerDecision;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

/**
 * Body of POST /claims/{claimId}/manager-approve.
 *
 *  APPROVE: every line approved in full. lines is ignored.
 *  PARTIAL: lines lists the lines to cut; a line that is not listed is approved in full.
 *           At least one line must be below its claimed amount, and the approved total must be above 0.
 *  REJECT:  the whole claim is rejected; remarks (the reason) is required.
 */
@Getter
@Setter
public class ManagerDecisionRequest {

    @NotNull(message = "decision is required (APPROVE, PARTIAL or REJECT)")
    private ManagerDecision decision;

    @Size(max = 500, message = "Remarks must be at most 500 characters")
    private String remarks;

    @Valid
    private List<ClaimLineDecision> lines;
}