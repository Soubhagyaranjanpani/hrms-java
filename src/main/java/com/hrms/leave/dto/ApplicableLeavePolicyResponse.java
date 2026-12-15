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
public class ApplicableLeavePolicyResponse {
    private Long leaveTypeId;
    private String leaveTypeName;
    private Boolean leaveTypeActive;
    private Integer maxDaysPerYear;
    private Boolean hasActivePolicy;
    private Long policyId;
    private LeaveAllocationMethod allocationMethod;
    private Boolean allowHalfDay;
    private Boolean allowBackdatedLeave;
    private Integer maxLeaveDaysPerRequest;
    private Boolean sandwichPolicyEnabled;
    private Boolean holidayIncludedInLeave;
    private Boolean weekendIncludedInLeave;
    private Boolean documentRequired;
}
