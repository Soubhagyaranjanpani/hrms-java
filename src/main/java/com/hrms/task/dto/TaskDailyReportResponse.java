package com.hrms.task.dto;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
public class TaskDailyReportResponse {
    private Long id;
    private Long taskId;
    private Long assignmentId;
    private String taskCode;
    private String taskTitle;
    private Long employeeId;
    private String employeeName;
    private Long managerId;
    private String managerName;
    private LocalDate reportDate;
    private Integer dayNumber;
    private String plannedWork;
    private String completedWork;
    private String workDescription;
    private String remainingWork;
    private Double hoursWorked;
    private Integer completionPercentage;
    private String blockers;
    private String tomorrowPlan;
    private String remarks;
    private String proofLink;
    private String proofFileName;
    private Boolean hasProofFile;
    private String status;
    private Boolean isDraft;
    private Integer revisionNumber;
    private Long parentReportId;
    private LocalDateTime submittedAt;
    private Long reviewedById;
    private String reviewedByName;
    private LocalDateTime reviewedAt;
    private String reviewFeedback;
    private String qualityRating;
    private Integer qualityScore;
    private Integer approvedProgressSnapshot;
    private Integer taskApprovedProgress;
    private Integer taskReportedProgress;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Boolean canDelete;
}
