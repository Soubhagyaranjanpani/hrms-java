package com.hrms.reimbursement.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * One row per step of a claim: submitted, approved, rejected, cancelled, paid.
 * This is a NEW table (reimbursement_claim_log, see reimbursement_log_table.sql) so the existing
 * reimbursement_claim table does not have to be altered. Rows are only ever inserted.
 * Statuses are stored as their DB labels ("Pending Manager"), as plain text.
 */
@Entity
@Getter
@Setter
@Table(name = "reimbursement_claim_log")
public class ReimbursementClaimLog {

    public static final String SUBMITTED = "SUBMITTED";
    public static final String APPROVED = "APPROVED";
    public static final String PARTIALLY_APPROVED = "PARTIALLY_APPROVED";
    public static final String REJECTED = "REJECTED";
    public static final String CANCELLED = "CANCELLED";
    public static final String PAID = "PAID";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "log_id")
    private Long logId;

    @Column(name = "claim_id", nullable = false)
    private Long claimId;

    @Column(name = "action", length = 20, nullable = false)
    private String action;

    @Column(name = "from_status", length = 20)
    private String fromStatus;

    @Column(name = "to_status", length = 20, nullable = false)
    private String toStatus;

    @Column(name = "acted_by_code", length = 20, nullable = false)
    private String actedByCode;

    @Column(name = "acted_by_name", length = 100)
    private String actedByName;

    @Column(name = "remarks", length = 500)
    private String remarks;

    @Column(name = "created_date", nullable = false, updatable = false)
    private LocalDateTime createdDate;

    @PrePersist
    protected void onCreate() {
        createdDate = LocalDateTime.now();
    }
}