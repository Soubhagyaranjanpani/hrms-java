package com.hrms.reimbursement.domain;

/** What the reporting manager decides in manager-approve. */
public enum ManagerDecision {
    /** Approve every line in full. */
    APPROVE,
    /** Approve less than claimed on one or more lines (a line can be cut to 0). */
    PARTIAL,
    /** Reject the whole claim. A reason is required. */
    REJECT
}