package com.hrms.increment.dto;

import com.hrms.increment.domain.IncrementProposalStatus;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class IncrementProposalResponse {
    private Long id;
    private Long cycleId;
    private String cycleName;

    private Long employeeId;
    private String employeeCode;
    private String employeeName;
    private String department;

    private Double currentPayScaleMin;
    private Double currentPayScaleMax;
    private Double incrementPercent;
    private Double newPayScaleMin;
    private Double newPayScaleMax;
    private Double incrementAmount;

    private IncrementProposalStatus status;
    private Long payRevisionId;
    private String approvedBy;
    private String remarks;
}
