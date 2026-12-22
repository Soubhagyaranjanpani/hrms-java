package com.hrms.task.dto;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class BulkTaskUpdateRequest {
    private List<Long> taskIds;
    private String priority;
    private Long departmentId;
    private Long branchId;
    private LocalDateTime dueDate;
    private String tags;
}
