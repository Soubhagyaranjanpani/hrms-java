package com.hrms.leave.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class SetLeaveBalanceRequest {
    private Long employeeId;
    private Long leaveTypeId;
    private Integer year;
    private String mode;
    private Double yearlyLeaveDays;
    private Double totalAllocated;
    private Double carriedForward;
    private Boolean overwriteExisting;
}
