package com.hrms.task.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class TaskDeadlineExtensionDto {
    private Long id;
    private Long taskId;
    private String taskCode;
    private String taskTitle;
    private Long assignmentId;
    private Long employeeId;
    private String employeeName;
    private Long leaveRequestId;
    private LocalDateTime previousDueDate;
    private LocalDateTime revisedDueDate;
    private Double extensionHours;
    private Double extensionDays;
    private String extensionType;
    private String approvalStatus;
    private String reason;
    private Long approvedById;
    private String approvedByName;
    private LocalDateTime approvedAt;
    private LocalDateTime createdAt;
}
