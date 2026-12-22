package com.hrms.task.dto;

import lombok.Data;

@Data
public class TaskDependencyDto {
    private Long id;
    private Long taskId;
    private Long dependsOnTaskId;
    private String dependsOnTaskCode;
    private String dependsOnTaskTitle;
    private String dependsOnTaskStatus;
    private Integer dependsOnApprovedProgress;
}
