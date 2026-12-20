package com.hrms.increment.domain;

import com.hrms.master.domain.RevisionReason;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * A named batch of increment proposals, e.g. "FY2026-27 Annual Increment".
 * Doesn't touch salary data itself - IncrementProposal does that, one row
 * per employee, each eventually becoming a real PayRevisionRecord.
 */
@Entity
@Getter
@Setter
@Table(name = "increment_cycles")
public class IncrementCycle {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "cycle_name", nullable = false, length = 100)
    private String cycleName;

    @Column(name = "effective_date", nullable = false)
    private LocalDate effectiveDate;

    // The PayRevisionReason every proposal in this cycle will be created with
    // (e.g. "Annual Increment") - reused from the existing master data table.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reason_id", nullable = false)
    private RevisionReason reason;

    @Column(name = "default_increment_percent", nullable = false)
    private Double defaultIncrementPercent;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private IncrementCycleStatus status = IncrementCycleStatus.DRAFT;

    @Column(name = "created_by", length = 20)
    private String createdBy;

    @Column(name = "created_on", updatable = false)
    private LocalDateTime createdOn;

    @PrePersist
    protected void onCreate() {
        this.createdOn = LocalDateTime.now();
    }
}
