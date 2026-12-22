package com.hrms.task.dto;

import lombok.Getter;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
public class PerformanceDashboardDto {
    private int totalEmployeesInScope;
    private int evaluatedEmployeesCount;
    private int insufficientDataEmployeesCount;
    private int totalManagersInScope;

    private long totalEligibleTasks;
    private long totalCompletedTasks;
    private long totalOverdueTasks;
    private long pendingReviewWorkload;

    private Double overallCompletionRate;
    private Double overallOnTimeDeliveryRate;
    private Double overallApprovedProgress;
    private Double overallCompositeScore;
    private Double overallAvgRating;

    private long completedReviewsCount;
    private long outstandingCount;

    private PerformancePolicyDto scoringPolicy;
    private List<TaskPerformanceSummaryDto.MonthlyTrendPoint> monthlyTrend;
    private List<TopPerformerResponse> topPerformers;
    private List<DepartmentPerformanceDto> departmentBreakdown;
}
