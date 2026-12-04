package com.hrms.reimbursement.dto;

import lombok.Getter;
import lombok.Setter;

import java.util.List;

/**
 * One claim with its lines and what the logged-in user may do with it
 * (the frontend shows or hides buttons from these flags). The timeline is GET /claims/{claimId}/history.
 */
@Getter
@Setter
public class ClaimDetailsResponse extends ClaimResponse {
    private List<ClaimLineResponse> lines;

    /** Owner and the claim is still a Draft: edit the claim and its lines, then submit. */
    private boolean canEdit;
    /** Owner and the claim is not yet approved: DELETE /claims/{claimId}. */
    private boolean canCancel;
    /** The user may approve or reject the claim now. */
    private boolean canAct;
    /** The user may record the payout (Finance or Admin, claim is Approved). */
    private boolean canMarkPaid;
    /** A sentence for the screen, e.g. "Waiting for Finance". */
    private String actionMessage;
}