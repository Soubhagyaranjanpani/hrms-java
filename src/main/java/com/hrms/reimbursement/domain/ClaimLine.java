package com.hrms.reimbursement.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.ColumnTransformer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Maps the table `claim_line`: one expense inside a claim (see claim_line.sql).
 *
 * claim_id points to reimbursement_claim.claim_id. bill_file holds the file id returned by
 * POST /attachments/upload. approved_amount stays null until the manager (or Finance) reviews the claim.
 * line_status is a Postgres enum, handled like the claim enums: converter + @ColumnTransformer.
 */
@Entity
@Getter
@Setter
@Table(name = "claim_line")
public class ClaimLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "line_id")
    private Long lineId;

    @Column(name = "claim_id", nullable = false, updatable = false)
    private Long claimId;

    @Column(name = "expense_date", nullable = false)
    private LocalDate expenseDate;

    @Column(name = "amount", precision = 12, scale = 2, nullable = false)
    private BigDecimal amount;

    @Column(name = "description", length = 500, nullable = false)
    private String description;

    @Column(name = "bill_file", length = 255)
    private String billFile;

    @Column(name = "approved_amount", precision = 12, scale = 2)
    private BigDecimal approvedAmount;

    @Convert(converter = ClaimLineStatusConverter.class)
    @ColumnTransformer(write = "?::claim_line_status")
    @Column(name = "line_status", nullable = false)
    private ClaimLineStatus lineStatus;

    @Column(name = "created_date", nullable = false, updatable = false)
    private LocalDateTime createdDate;

    @Column(name = "modified_date")
    private LocalDateTime modifiedDate;

    @PrePersist
    protected void onCreate() {
        if (lineStatus == null) lineStatus = ClaimLineStatus.PENDING;
        createdDate = LocalDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        modifiedDate = LocalDateTime.now();
    }
}