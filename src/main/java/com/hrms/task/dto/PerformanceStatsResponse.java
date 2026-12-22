package com.hrms.task.dto;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class PerformanceStatsResponse {

    private Double avgRating;
    private Integer completedReviews;
    private Integer goalAchievementPct;
    private Integer outstandingCount;

    // Real task-integrated summary metrics
    private Boolean hasEvaluationData;
    private Double avgCompletionRate;
    private Double avgOnTimeDeliveryRate;
    private Double avgApprovedProgress;
    private Double avgReportApprovalRate;
    private Double avgReportingConsistencyRate;
    private Integer totalEligibleTasks;
    private Integer totalCompletedTasks;
    private Integer totalOverdueTasks;
}
