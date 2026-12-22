package com.hrms.task.dto;

import lombok.Data;

import java.time.LocalDate;

@Data
public class TaskDailyReportRequest {
    private LocalDate reportDate;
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
    private Boolean saveAsDraft;
}
