package com.hrms.fnf.dto;

import com.hrms.fnf.domain.FnfStatus;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Getter
@Setter
public class FullAndFinalSettlementResponse {
    private Long id;

    private Long employeeId;
    private String employeeCode;
    private String employeeName;
    private String department;

    private LocalDate lastWorkingDay;
    private Double yearsOfService;
    private Double lastDrawnBasicPlusDa;

    private Double leaveBalanceDays;
    private Double leaveEncashmentAmount;

    private Boolean gratuityEligible;
    private Double gratuityAmount;

    private Double pendingReimbursementAmount;
    private Double outstandingLoanBalance;

    private Integer noticePeriodShortfallDays;
    private Double noticePeriodShortfallAmount;

    private Double grossSettlementAmount;
    private Double totalDeductions;
    private Double netSettlementAmount;

    private FnfStatus status;
    private LocalDateTime calculatedOn;
    private String approvedBy;
    private String payoutYearMonth;
    private String remarks;
}
