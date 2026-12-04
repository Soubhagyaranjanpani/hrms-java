package com.hrms.reimbursement.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.ColumnTransformer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Maps the existing `reimbursement_claim` table. The table is NOT changed by this module.
 *
 * emp_id holds the employee's employee_code (varchar(20)), not employees.id.
 * category / status / payout_mode are Postgres enums: the converters translate to the DB labels, and
 * @ColumnTransformer casts the value to the enum type on insert/update (Postgres rejects a
 * plain varchar for an enum column). Filtering by status is done with native queries (cast(status as text)).
 * Who approved, when and why a claim was rejected is kept in reimbursement_claim_log (see ReimbursementClaimLog).
 */
@Entity
@Getter
@Setter
@Table(name = "reimbursement_claim")
public class ReimbursementClaim {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "claim_id")
    private Long claimId;

    @Column(name = "emp_id", length = 20, nullable = false)
    private String empId;

    @Convert(converter = ClaimCategoryConverter.class)
    @ColumnTransformer(write = "?::claim_category")
    @Column(name = "category", nullable = false)
    private ClaimCategory category;

    @Column(name = "project", length = 50)
    private String project;

    @Convert(converter = ClaimStatusConverter.class)
    @ColumnTransformer(write = "?::claim_status")
    @Column(name = "status", nullable = false)
    private ClaimStatus status;

    /** NOT NULL with no DB default: set when the draft is created and again when it is submitted. */
    @Column(name = "submitted_on", nullable = false)
    private LocalDate submittedOn;

    @Column(name = "total_amount", precision = 12, scale = 2, nullable = false)
    private BigDecimal totalAmount;

    @Convert(converter = ClaimPayoutModeConverter.class)
    @ColumnTransformer(write = "?::claim_payout_mode")
    @Column(name = "payout_mode")
    private ClaimPayoutMode payoutMode;

    @Column(name = "payout_date")
    private LocalDate payoutDate;

    @Column(name = "created_by", length = 20)
    private String createdBy;

    @Column(name = "created_date", nullable = false, updatable = false)
    private LocalDateTime createdDate;

    @Column(name = "modified_by", length = 20)
    private String modifiedBy;

    @Column(name = "modified_date")
    private LocalDateTime modifiedDate;

    @PrePersist
    protected void onCreate() {
        if (submittedOn == null) submittedOn = LocalDate.now();
        if (status == null) status = ClaimStatus.DRAFT;
        if (totalAmount == null) totalAmount = BigDecimal.ZERO;
        createdDate = LocalDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        modifiedDate = LocalDateTime.now();
    }
}
