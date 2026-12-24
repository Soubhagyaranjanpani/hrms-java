package com.hrms.fnf.domain;

import com.hrms.employee.domain.Employee;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Scope: this covers the EXIT-SPECIFIC items only - leave encashment, gratuity,
 * recovery of outstanding loans, notice-period shortfall, and any approved-but-unpaid
 * reimbursement claims. It does NOT compute the employee's final month's regular salary
 * (days worked x rate) - that's the existing monthly payroll run's job, same as any
 * other month. Treat this as "what's owed/recovered on top of the final regular payslip."
 *
 * All figures are snapshotted at calculation time (same pattern as ArrearRecord): if
 * the employee's leave balance or an underlying loan changes afterward, an already-
 * APPROVED/PAID settlement does not silently drift with it.
 */
@Entity
@Getter
@Setter
@Table(name = "full_and_final_settlements")
public class FullAndFinalSettlement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Column(name = "last_working_day", nullable = false)
    private LocalDate lastWorkingDay;

    @Column(name = "years_of_service", nullable = false)
    private Double yearsOfService;

    @Column(name = "last_drawn_basic_plus_da", nullable = false)
    private Double lastDrawnBasicPlusDa;

    @Column(name = "leave_balance_days", nullable = false)
    private Double leaveBalanceDays;

    @Column(name = "leave_encashment_amount", nullable = false)
    private Double leaveEncashmentAmount;

    @Column(name = "gratuity_eligible", nullable = false)
    private Boolean gratuityEligible;

    @Column(name = "gratuity_amount", nullable = false)
    private Double gratuityAmount;

    @Column(name = "pending_reimbursement_amount", nullable = false)
    private Double pendingReimbursementAmount;

    @Column(name = "outstanding_loan_balance", nullable = false)
    private Double outstandingLoanBalance;

    @Column(name = "notice_period_shortfall_days", nullable = false)
    private Integer noticePeriodShortfallDays = 0;

    @Column(name = "notice_period_shortfall_amount", nullable = false)
    private Double noticePeriodShortfallAmount = 0.0;

    @Column(name = "gross_settlement_amount", nullable = false)
    private Double grossSettlementAmount;

    @Column(name = "total_deductions", nullable = false)
    private Double totalDeductions;

    @Column(name = "net_settlement_amount", nullable = false)
    private Double netSettlementAmount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private FnfStatus status = FnfStatus.CALCULATED;

    @Column(name = "calculated_on", updatable = false)
    private LocalDateTime calculatedOn;

    @Column(name = "approved_by", length = 20)
    private String approvedBy;

    @Column(name = "approved_on")
    private LocalDateTime approvedOn;

    @Column(name = "payout_year_month", length = 7)
    private String payoutYearMonth;

    @Column(length = 500)
    private String remarks;

    @PrePersist
    protected void onCreate() {
        this.calculatedOn = LocalDateTime.now();
    }
}
