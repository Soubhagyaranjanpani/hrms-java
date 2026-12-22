package com.hrms.task.dto;

import lombok.Getter;
import lombok.Setter;

import java.util.List;
import java.util.Map;

@Getter
@Setter
public class TaskProgressSummaryDto {
    private long totalAssignedTasks;
    private long notStartedTasks;
    private long inProgressTasks;
    private long completedTasks;
    private long overdueTasks;
    private long pendingReviewTasks;
    private long changeRequestedTasks;
    private long draftTasks;
    private long rejectedTasks;
    private long cancelledTasks;
    private long subtasksCount;
    private long pendingDailyReports;
    private long approvedReports;
    private long rejectedReports;
    private double overallCompletionPercentage;
    private double taskCompletionRate;
    private Map<String, Long> statusBreakdown;
    private List<DailyProgressPoint> dailyTrend;
}
