package com.hrms.task.dto;

import lombok.Data;

import java.util.List;

@Data
public class TaskDashboardOverviewResponse {
    private TaskDashboardSummaryResponse summary;
    private List<TaskWorkloadItemResponse> workload;
    private List<TaskActivityResponse> recentActivity;
    private List<TaskResponse> upcomingDeadlines;
}
