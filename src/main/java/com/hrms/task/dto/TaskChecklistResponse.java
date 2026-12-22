package com.hrms.task.dto;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class TaskChecklistResponse {
    private Long id;
    private Long taskId;
    private String title;
    private Boolean isCompleted;
    private LocalDateTime createdAt;
    private List<ChecklistItemDto> items = new ArrayList<>();

    @Data
    public static class ChecklistItemDto {
        private Long id;
        private Long checklistId;
        private String title;
        private Boolean isCompleted;
        private LocalDateTime completedAt;
        private Long completedById;
    }
}
