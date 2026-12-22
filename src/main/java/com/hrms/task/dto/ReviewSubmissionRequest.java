package com.hrms.task.dto;

import lombok.Data;

@Data
public class ReviewSubmissionRequest {
    private Boolean approved;
    private String comment;   // required when rejecting
    private String rating;    // optional: LOW, MEDIUM, HIGH
    private Integer ratingScore; // optional: 1, 2, 3
}
