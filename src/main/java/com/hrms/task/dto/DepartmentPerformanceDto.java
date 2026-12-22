package com.hrms.task.dto;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class DepartmentPerformanceDto {
    private Long departmentId;
    private String departmentName;
    private Long branchId;
    private String branchName;
    private int memberCount;
    private int evaluatedMembersCount;
    private long eligibleTasks;
    private long completedTasks;
    private long overdueTasks;
    private Double completionRate;
    private Double onTimeDeliveryRate;
    private Double avgApprovedProgress;
    private Double avgCompositeScore;
}
