package com.hrms.leave.domain;

import com.hrms.leave.domain.enums.LeaveAllocationMethod;
import com.hrms.leave.domain.enums.LeaveExpiryType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Data;

@Entity
@Table(name = "leave_policy")
@Data
public class LeavePolicy {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne
    private LeaveType leaveType;

    @Enumerated(EnumType.STRING)
    @Column(name = "allocation_method", length = 32)
    private LeaveAllocationMethod allocationMethod;

    private Boolean carryForwardAllowed;
    private Integer maxCarryForwardDays;

    @Enumerated(EnumType.STRING)
    private LeaveExpiryType expiryType;

    private Boolean accrualEnabled;
    private Integer accrualPerMonth;

    private Boolean requiresApproval;
    private Integer maxApprovalLevels;

    private Boolean sandwichPolicyEnabled;
    private Boolean holidayIncludedInLeave;
    private Boolean weekendIncludedInLeave;

    private Boolean allowHalfDay;
    private Boolean allowBackdatedLeave;
    private Integer maxLeaveDaysPerRequest;
    private Boolean documentRequired;

    private Boolean isActive = true;
}