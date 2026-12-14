package com.hrms.leave.dto;

import com.hrms.leave.domain.enums.LeaveAllocationMethod;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LeaveBalanceResponse {
    private Long leaveTypeId;
    private String leaveTypeName;
    private Double totalAllocated;
    private Double carriedForward;
    private Double remaining;
    private Double used;
    private Integer year;
    private Integer maxDaysPerYear;
    private Boolean hasActivePolicy;
    private Boolean allowHalfDay;
    private Boolean allowBackdatedLeave;
    private Integer maxLeaveDaysPerRequest;
    private Boolean documentRequired;
    private LeaveAllocationMethod allocationMethod;
    private Double autoCalculatedFromJoining;
    private Double monthsFromJoining;
    private Boolean balanceInitialized;
}
