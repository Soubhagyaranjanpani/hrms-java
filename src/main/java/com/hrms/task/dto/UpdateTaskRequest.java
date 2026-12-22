package com.hrms.task.dto;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.List;

@Getter
@Setter
public class UpdateTaskRequest {

    private String title;
    private String description;
    private String note;
    private String priority;        // LOW, MEDIUM, HIGH, CRITICAL
    private Long assignedToId;
    private List<Long> assignedToIds;
    private Boolean unassign;
    private Long departmentId;
    private Long branchId;
    private LocalDateTime startDate;
    private LocalDateTime dueDate;
    private Integer estimatedHours;
    private Integer actualHours;
    private String effort;
    private String tags;
    private Integer progress;       // optional manual progress update
    private java.math.BigDecimal weight;
    private Boolean isMandatory;
    private Long version;           // optimistic locking check
}
