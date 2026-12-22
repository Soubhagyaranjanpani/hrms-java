package com.hrms.task.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class TaskWorkloadItemResponse {
    private Long employeeId;
    private String employeeCode;
    private String employeeName;
    private String role;
    private String departmentName;
    private long totalAssigned;
    private long activeCount;
    private long pendingAcceptanceCount;
    private long inReviewCount;
    private long overdueCount;
    private long completedCount;
    private long estimatedHours;
    private long actualHours;
}
