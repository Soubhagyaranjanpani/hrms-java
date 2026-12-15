package com.hrms.leave.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LeavePreviewResponse {
    private boolean valid;
    private Long leaveTypeId;
    private String leaveTypeName;
    private Double chargeableDays;
    private Double annualEntitlement;
    private Double creditedEntitlement;
    private Double carriedForward;
    private Double used;
    private Double availableBalance;
    private Integer balanceYear;
    private LocalDate joiningDate;
    private String reportingManagerName;
    private LocalDate joiningBackOn;
    private String joiningBackOnNote;
    private List<String> validationErrors;
}
