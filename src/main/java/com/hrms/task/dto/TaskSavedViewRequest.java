package com.hrms.task.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class TaskSavedViewRequest {
    private String name;
    private String viewType;
    private Boolean isShared;
    private Boolean isDefault;
    private String configJson;
}
