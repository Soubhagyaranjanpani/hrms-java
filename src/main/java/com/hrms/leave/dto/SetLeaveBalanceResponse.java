package com.hrms.leave.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SetLeaveBalanceResponse {
    private Integer year;
    private int employeesProcessed;
    private int createdCount;
    private int updatedCount;
    private int skippedCount;
}
