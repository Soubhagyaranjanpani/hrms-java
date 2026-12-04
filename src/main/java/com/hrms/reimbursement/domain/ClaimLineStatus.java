package com.hrms.reimbursement.domain;

/**
 * Java side of the line status of `claim_line` (Postgres enum `claim_line_status`).
 * Labels: Pending, Approved, Partially Approved, Rejected.
 */
public enum ClaimLineStatus {
    PENDING("Pending"),
    APPROVED("Approved"),
    PARTIALLY_APPROVED("Partially Approved"),
    REJECTED("Rejected");

    private final String label;

    ClaimLineStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public static ClaimLineStatus fromLabel(String label) {
        for (ClaimLineStatus s : values()) {
            if (s.label.equalsIgnoreCase(label) || s.name().equalsIgnoreCase(label)) return s;
        }
        throw new IllegalArgumentException("Unknown claim_line_status value in DB: " + label);
    }
}