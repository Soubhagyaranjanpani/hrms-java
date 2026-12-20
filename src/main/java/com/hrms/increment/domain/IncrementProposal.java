package com.hrms.increment.domain;

import com.hrms.employee.domain.Employee;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * One row per employee per cycle. currentPayScale{Min,Max} are a snapshot taken
 * when the proposal was generated (same resolution CreatePayRevisionUseCase
 * already uses: latest PayRevisionRecord's revised scale, or 0 if none exists).
 * new{Min,Max} = current x (1 + incrementPercent/100), scaled proportionally so
 * the band width is preserved.
 */
@Entity
@Getter
@Setter
@Table(name = "increment_proposals",
        uniqueConstraints = @UniqueConstraint(columnNames = {"cycle_id", "employee_id"}))
public class IncrementProposal {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cycle_id", nullable = false)
    private IncrementCycle cycle;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Column(name = "current_pay_scale_min", nullable = false)
    private Double currentPayScaleMin;

    @Column(name = "current_pay_scale_max", nullable = false)
    private Double currentPayScaleMax;

    @Column(name = "increment_percent", nullable = false)
    private Double incrementPercent;

    @Column(name = "new_pay_scale_min", nullable = false)
    private Double newPayScaleMin;

    @Column(name = "new_pay_scale_max", nullable = false)
    private Double newPayScaleMax;

    @Column(name = "increment_amount", nullable = false)
    private Double incrementAmount; // newPayScaleMax - currentPayScaleMax, the headline number

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private IncrementProposalStatus status = IncrementProposalStatus.PROPOSED;

    // Set once APPLIED - the PayRevisionRecord this proposal turned into.
    @Column(name = "pay_revision_id")
    private Long payRevisionId;

    @Column(name = "approved_by", length = 20)
    private String approvedBy;

    @Column(name = "approved_on")
    private LocalDateTime approvedOn;

    @Column(length = 500)
    private String remarks;
}
