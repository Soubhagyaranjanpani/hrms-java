package com.hrms.task.dto;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ManagerPerformanceDto {
    private Long managerId;
    private String managerCode;
    private String managerName;
    private Long departmentId;
    private String departmentName;
    private Long branchId;
    private String branchName;
    private int teamSize;

    // Manager's own assigned tasks
    private int ownAssignedTasks;
    private int ownEligibleTasks;
    private int ownCompletedTasks;
    private Double ownCompletionRate;
    private Double ownAvgApprovedProgress;

    // Team tasks (aggregated across direct reports, volume-weighted)
    private int teamTotalTasks;
    private int teamEligibleTasks;
    private int teamCompletedTasks;
    private int teamOverdueTasks;
    private int teamOnTimeCompletedTasks;
    private int teamLateCompletedTasks;
    private Double teamCompletionRate;
    private Double teamDeadlineComplianceRate;
    private Double teamAvgApprovedProgress;

    // Review workload & turnaround
    private int pendingReviewWorkload;
    private int reviewedSubmissionsCount;
    private Double avgReviewTurnaroundHours;

    private Double compositeScore;
    private Double derivedRatingOutOf5;
    private boolean hasEvaluationData;
    private String calculationStatus;
}
