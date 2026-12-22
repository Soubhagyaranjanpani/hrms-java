package com.hrms.task.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class TaskNotificationResponse {
    private Long id;
    private Long taskId;
    private Long recipientId;
    private Long triggeredById;
    private String notificationType;
    private String title;
    private String message;
    private Boolean isRead;
    private LocalDateTime createdAt;
    private LocalDateTime readAt;
}
