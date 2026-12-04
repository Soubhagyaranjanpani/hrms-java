package com.hrms.reimbursement.domain;

/**
 * Java side of the Postgres enum `claim_payout_mode`.
 * Labels match: SELECT unnest(enum_range(NULL::claim_payout_mode));  ->  Payroll, Bank Transfer
 */
public enum ClaimPayoutMode {
    PAYROLL("Payroll"),
    BANK_TRANSFER("Bank Transfer");

    private final String label;

    ClaimPayoutMode(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public static ClaimPayoutMode fromLabel(String label) {
        for (ClaimPayoutMode m : values()) {
            if (m.label.equalsIgnoreCase(label) || m.name().equalsIgnoreCase(label)) return m;
        }
        throw new IllegalArgumentException("Unknown claim_payout_mode value in DB: " + label);
    }
}
