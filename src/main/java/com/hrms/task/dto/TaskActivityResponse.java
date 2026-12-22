package com.hrms.task.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class TaskActivityResponse {
    private Long id;
    private Long taskId;
    private String taskCode;
    private String taskTitle;
    private Long actorId;
    private String actorName;
    private String action;
    private String actionType;
    private String fieldName;
    private String oldValue;
    private String newValue;
    private String description;
    private Boolean taskDeleted;
    private LocalDateTime createdAt;
}
