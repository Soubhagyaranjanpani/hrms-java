package com.hrms.increment.domain;

public enum IncrementProposalStatus {
    PROPOSED,   // generated, percent can still be adjusted
    APPROVED,   // locked in, ready to apply
    REJECTED,
    APPLIED     // a real PayRevisionRecord now exists for this
}
