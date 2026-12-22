package com.hrms.task.dto;

import lombok.Data;
import java.time.LocalDateTime;
import java.util.List;

@Data
public class TaskCreateRequest {
    private String title;
    private String description;
    private String note;
    private String priority;        // LOW, MEDIUM, HIGH, CRITICAL
    private String status;          // optional: DRAFT or PENDING_APPROVAL
    private Long assignedToId;
    private List<Long> assignedToIds; // optional: per-task multi-assignee support
    private String assignmentMode;  // optional: SHARED vs SEPARATE_COPIES
    private Long departmentId;
    private Long branchId;
    private LocalDateTime startDate;
    private LocalDateTime dueDate;
    private Integer estimatedHours;
    private String effort;          // e.g. "3 days"
    private String tags;            // comma-separated
    private Long parentTaskId;
    private java.math.BigDecimal weight;
    private Boolean isMandatory;
    private Boolean applySuggestedExtension;
    private LocalDateTime suggestedDueDate;
    private String keepOriginalDeadlineReason;
}
