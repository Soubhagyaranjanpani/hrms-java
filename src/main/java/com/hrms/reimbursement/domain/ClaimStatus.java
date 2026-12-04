package com.hrms.reimbursement.domain;

/**
 * Java side of the Postgres enum `claim_status` (table default is 'Draft').
 *
 * Flow:  DRAFT -> PENDING_MANAGER -> PENDING_FINANCE -> APPROVED -> PAID
 *        REJECTED (from either pending stage) and CANCELLED (before approval) are end states.
 *
 * Labels match: SELECT unnest(enum_range(NULL::claim_status));
 */
public enum ClaimStatus {
    DRAFT("Draft"),
    PENDING_MANAGER("Pending Manager"),
    PENDING_FINANCE("Pending Finance"),
    APPROVED("Approved"),
    PAID("Paid"),
    REJECTED("Rejected"),
    CANCELLED("Cancelled");

    private final String label;

    ClaimStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    /** true while somebody still has to approve or reject the claim. */
    public boolean isPending() {
        return this == PENDING_MANAGER || this == PENDING_FINANCE;
    }

    /** Who must act while the claim is in this status, or null when nobody has to. */
    public String approverTitle() {
        return switch (this) {
            case PENDING_MANAGER -> "Reporting Manager";
            case PENDING_FINANCE -> "Finance";
            default -> null;
        };
    }

    public static ClaimStatus fromLabel(String label) {
        for (ClaimStatus s : values()) {
            if (s.label.equalsIgnoreCase(label) || s.name().equalsIgnoreCase(label)) return s;
        }
        throw new IllegalArgumentException("Unknown claim_status value in DB: " + label);
    }
}
