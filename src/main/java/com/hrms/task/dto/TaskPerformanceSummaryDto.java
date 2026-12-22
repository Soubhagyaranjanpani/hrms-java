package com.hrms.task.dto;

import lombok.Data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
public class TaskPerformanceSummaryDto {
    private Long employeeId;
    private String employeeCode;
    private String employeeName;
    private String roleName;
    private Long departmentId;
    private String departmentName;
    private Long branchId;
    private String branchName;

    private LocalDate periodStart;
    private LocalDate periodEnd;
    private String reviewCycle;

    private boolean hasEvaluationData;
    private String calculationStatus; // NO_EVALUATION_DATA | CALCULATED_DRAFT | OFFICIAL_POLICY | FINALIZED

    private int totalAssignedTasks;
    private int eligibleTasks;
    private int completedTasks;
    private int pendingTasks;
    private int overdueTasks;
    private int onTimeCompletedTasks;
    private int lateCompletedTasks;
    private int completedWithValidDueDate;

    private Double taskCompletionRate;        // null if eligibleTasks == 0
    private Double onTimeDeliveryRate;        // null if completedWithValidDueDate == 0
    private Double avgApprovedProgress;       // null if eligibleTasks == 0
    private Double reportApprovalRate;        // null if reviewedReports == 0
    private Double reportingConsistencyRate;  // null if expectedWorkingDays == 0

    private int dailyReportsSubmitted;
    private int dailyReportsApproved;
    private int dailyReportsRejected;
    private int reviewedReports;
    private int pendingReportReviews;
    private int revisionRequestsCount;
    private int expectedWorkingDays;
    private int activeReportedDays;
    private int approvedLeaveDaysExcluded;
    private int holidayOrWeeklyOffDaysExcluded;

    private Double managerQualityRating;      // 1.0 - 3.0 scale from approved/reviewed reports
    private Double managerQualityRatingOutOf5;// normalized 1.0 - 5.0
    private Double actualHours;
    private Double estimatedHours;

    private Double compositeScore;            // 0 - 100, null when no meaningful data
    private Double derivedRatingOutOf5;       // 1.0 - 5.0, null when no meaningful data
    private PerformancePolicyDto policy;

    private List<MonthlyTrendPoint> monthlyTrend = new ArrayList<>();
    private List<PerformanceResponse.TaskContributionItem> taskContributions = new ArrayList<>();
    private List<FeedbackItem> recentFeedback = new ArrayList<>();

    @Data
    public static class MonthlyTrendPoint {
        private String yearMonth;
        private String label;
        private int eligibleTasks;
        private int completedTasks;
        private Double completionRate;
        private Double avgApprovedProgress;
        private Double onTimeDeliveryRate;
        private int reportsSubmitted;
        private int reportsApproved;
    }

    @Data
    public static class FeedbackItem {
        private Long submissionId;
        private Long taskId;
        private String taskCode;
        private String taskTitle;
        private String reviewerName;
        private String qualityRating;
        private String feedback;
        private String reviewedAt;
    }
}
