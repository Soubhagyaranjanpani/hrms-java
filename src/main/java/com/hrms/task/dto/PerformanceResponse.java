package com.hrms.task.dto;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Getter
@Setter
public class PerformanceResponse {

    private Long id;
    private Long employeeId;
    private String employeeCode;
    private String name;             // firstName + lastName
    private String roleName;
    private String department;
    private Long departmentId;
    private String branchName;
    private Long branchId;

    private Double rating;           // out of 5.0, null if no evaluation data
    private Integer totalGoals;
    private Integer achievedGoals;
    private String improvementPercent; // "+12%"
    private String status;           // Outstanding, Excellent, Great, Good, Satisfactory, Pending Data
    private String reviewCycle;
    private LocalDate periodStart;
    private LocalDate periodEnd;

    // Traceable task-integrated metrics
    private Integer totalAssignedTasks;
    private Integer eligibleTasks;
    private Integer completedTasks;
    private Integer pendingTasks;
    private Integer overdueTasks;
    private Integer onTimeCompletedTasks;
    private Integer lateCompletedTasks;
    private Double taskCompletionRate;
    private Double onTimeDeliveryRate;
    private Double avgApprovedProgress;
    private Double reportApprovalRate;
    private Double reportingConsistencyRate;
    private Integer dailyReportsSubmitted;
    private Integer dailyReportsApproved;
    private Integer revisionRequestsCount;
    private Double managerQualityRating;
    private Double actualHours;
    private Double estimatedHours;
    private Double compositeScore;
    private String calculationStatus;
    private Boolean isFinalized;
    private Boolean policyIsOfficial;
    private String managerFeedback;
    private String reviewerName;
    private LocalDateTime reviewedAt;
    private List<TaskContributionItem> taskContributions;

    @Getter
    @Setter
    public static class TaskContributionItem {
        private Long taskId;
        private String taskCode;
        private String taskTitle;
        private String taskStatus;
        private Integer approvedProgress;
        private Double allocationWeight;
        private Boolean completedOnTime;
        private Boolean completedLate;
        private LocalDateTime dueDate;
        private LocalDateTime completedAt;
        private Double actualHours;
        private Double estimatedHours;
        private Integer approvedReportsCount;
        private Integer rejectedReportsCount;
        private Double avgQualityScore;
    }
}
