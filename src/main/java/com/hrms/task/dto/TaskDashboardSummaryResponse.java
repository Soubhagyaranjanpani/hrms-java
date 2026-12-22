package com.hrms.task.dto;

import lombok.Data;

import java.util.LinkedHashMap;
import java.util.Map;

@Data
public class TaskDashboardSummaryResponse {
    private long totalTasks;
    private long pendingTasks;
    private long inProgressTasks;
    private long completedTasks;
    private long overdueTasks;
    private long pendingReviewTasks;
    private long subtasksCount;
    private int completionRate;
    private int completionPercentage;

    private long dailyReports;
    private long pendingDailyReports;

    private long draftTasks;
    private long changeRequestedTasks;
    private long rejectedTasks;
    private long unreadNotifications;

    private Map<String, Long> statusBreakdown = new LinkedHashMap<>();
}
