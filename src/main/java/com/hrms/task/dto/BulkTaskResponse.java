package com.hrms.task.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class BulkTaskResponse {
    private int totalRequested;
    private int createdCount;
    private int skippedCount;
    private List<TaskResponse> tasks = new ArrayList<>();
    private List<BulkTaskFailure> skipped = new ArrayList<>();

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BulkTaskFailure {
        private String taskTitle;
        private Long assigneeId;
        private String assigneeName;
        private String reason;
    }
}
