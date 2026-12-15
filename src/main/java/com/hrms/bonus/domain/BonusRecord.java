package com.hrms.bonus.domain;

import com.hrms.employee.domain.Employee;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * One row per employee per financial year (e.g. "2025-26").
 * A unique constraint prevents calculating the same employee/year twice —
 * re-running "calculate" updates the existing CALCULATED row instead of
 * duplicating it (an already APPROVED/PAID row is left untouched).
 */
@Entity
@Getter
@Setter
@Table(name = "bonus_records",
        uniqueConstraints = @UniqueConstraint(columnNames = {"employee_id", "financial_year"}))
public class BonusRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Column(name = "financial_year", nullable = false, length = 10)
    private String financialYear;      // "2025-26"

    @Column(name = "eligible_wage", nullable = false)
    private Double eligibleWage = 0.0; // avg monthly (basic+DA) used for the eligibility check

    @Column(name = "calculation_base", nullable = false)
    private Double calculationBase = 0.0; // sum of (basic+DA) per month, each capped at the calc ceiling

    @Column(name = "bonus_percent", nullable = false)
    private Double bonusPercent = 0.0; // the rate actually applied (clamped to statutory min/max)

    @Column(name = "bonus_amount", nullable = false)
    private Double bonusAmount = 0.0;

    @Column(name = "months_considered", nullable = false)
    private Integer monthsConsidered = 0;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BonusStatus status = BonusStatus.CALCULATED;

    @Column(name = "calculated_on", updatable = false)
    private LocalDateTime calculatedOn;

    @Column(name = "approved_by", length = 20)
    private String approvedBy;

    @Column(name = "approved_on")
    private LocalDateTime approvedOn;

    @Column(name = "payout_year_month", length = 7)
    private String payoutYearMonth; // which PayrollRecord month it was paid into, once PAID

    @Column(length = 500)
    private String remarks;

    @PrePersist
    protected void onCreate() {
        this.calculatedOn = LocalDateTime.now();
    }
}