package com.hrms.arrear.domain;

import com.hrms.employee.domain.Employee;
import com.hrms.payrevision.domain.PayRevisionRecord;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * One row per PayRevisionRecord that was applied retroactively — i.e. its
 * effectiveDate is earlier than the month payroll actually started paying
 * the revised amount. The arrear is the gap: (revised - previous monthly
 * pay) x number of months not yet caught up.
 *
 * monthlyDifference/perMonth values are snapshotted at calculation time —
 * if someone edits the PayRevisionRecord afterward, an already-CALCULATED
 * (or later APPROVED/PAID) arrear does NOT silently change with it.
 */
@Entity
@Getter
@Setter
@Table(name = "arrear_records",
        uniqueConstraints = @UniqueConstraint(columnNames = {"pay_revision_id"}))
public class ArrearRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pay_revision_id", nullable = false)
    private PayRevisionRecord payRevision;

    @Column(name = "from_year_month", nullable = false, length = 7)
    private String fromYearMonth;   // effectiveDate's month, "YYYY-MM"

    @Column(name = "to_year_month", nullable = false, length = 7)
    private String toYearMonth;     // last month being caught up, "YYYY-MM"

    @Column(name = "months_count", nullable = false)
    private Integer monthsCount;

    @Column(name = "monthly_difference", nullable = false)
    private Double monthlyDifference; // snapshot of payRevision.incrementAmount

    @Column(name = "arrear_amount", nullable = false)
    private Double arrearAmount;      // monthlyDifference * monthsCount

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ArrearStatus status = ArrearStatus.CALCULATED;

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