package com.hrms.reimbursement.domain;

/** Filter tabs of the Approvals page. Draft claims never appear there. */
public enum ClaimApprovalTab {
    ALL,
    /** Waiting for the logged-in user's approval right now. */
    PENDING_FOR_ME,
    /** Pending Manager or Pending Finance. */
    PENDING,
    /** Approved or Paid. */
    APPROVED,
    REJECTED
}
