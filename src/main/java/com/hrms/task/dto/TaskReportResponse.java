package com.hrms.task.dto;

import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class TaskReportResponse {
    private TaskDashboardSummaryResponse summary;
    private List<DepartmentReportRow> departmentBreakdown;
    private List<TaskWorkloadItemResponse> employeeWorkload;
    private Map<String, Long> priorityBreakdown;

    @Data
    public static class DepartmentReportRow {
        private Long departmentId;
        private String departmentName;
        private long totalTasks;
        private long completedTasks;
        private long inProgressTasks;
        private long overdueTasks;
        private int completionRate;
    }
}
