package com.hrms.arrear.dto;

import com.hrms.arrear.domain.ArrearStatus;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Getter
@Setter
public class ArrearRecordResponse {
    private Long id;

    private Long employeeId;
    private String employeeCode;
    private String employeeName;
    private String department;

    private Long payRevisionId;
    private String payRevisionOrderNumber;
    private LocalDate payRevisionEffectiveDate;

    private String fromYearMonth;
    private String toYearMonth;
    private Integer monthsCount;
    private Double monthlyDifference;
    private Double arrearAmount;

    private ArrearStatus status;
    private LocalDateTime calculatedOn;
    private String approvedBy;
    private LocalDateTime approvedOn;
    private String payoutYearMonth;
    private String remarks;
}