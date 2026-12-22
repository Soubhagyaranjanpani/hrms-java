package com.hrms.task.dto;

import lombok.Data;

@Data
public class TaskDailyReportReviewRequest {
    private Boolean approved;
    private String decision; // APPROVED, CHANGES_REQUESTED, REJECTED
    private String feedback;
    private String rating;   // LOW, MEDIUM, HIGH
    private Integer ratingScore; // 1, 2, 3
}
