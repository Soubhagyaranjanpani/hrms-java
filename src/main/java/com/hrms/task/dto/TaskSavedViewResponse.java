package com.hrms.task.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class TaskSavedViewResponse {
    private Long id;
    private Long ownerId;
    private String name;
    private String viewType;
    private Boolean isShared;
    private Boolean isDefault;
    private String configJson;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
