package com.hrms.bonus.dto;

import com.hrms.bonus.domain.BonusStatus;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
public class BonusRecordResponse {
    private Long id;

    private Long employeeId;
    private String employeeCode;
    private String employeeName;
    private String department;

    private String financialYear;
    private Double eligibleWage;
    private Double calculationBase;
    private Double bonusPercent;
    private Double bonusAmount;
    private Integer monthsConsidered;

    private BonusStatus status;
    private LocalDateTime calculatedOn;
    private String approvedBy;
    private LocalDateTime approvedOn;
    private String payoutYearMonth;
    private String remarks;
}