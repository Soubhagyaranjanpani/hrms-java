package com.hrms.reimbursement.domain;

/**
 * Java side of the Postgres enum `claim_category`.
 * The API uses the constant name (e.g. TRAVEL); the DB uses {@link #getLabel()}.
 *
 * Labels match: SELECT unnest(enum_range(NULL::claim_category));
 */
public enum ClaimCategory {
    TRAVEL("Travel"),
    FOOD("Food"),
    INTERNET("Internet"),
    MEDICAL("Medical"),
    RELOCATION("Relocation"),
    TRAINING("Training"),
    OTHER("Other");

    private final String label;

    ClaimCategory(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public static ClaimCategory fromLabel(String label) {
        for (ClaimCategory c : values()) {
            if (c.label.equalsIgnoreCase(label) || c.name().equalsIgnoreCase(label)) return c;
        }
        throw new IllegalArgumentException("Unknown claim_category value in DB: " + label);
    }
}
