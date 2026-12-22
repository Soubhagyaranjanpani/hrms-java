package com.hrms.task.dto;

import lombok.Data;

import java.util.List;

@Data
public class BulkTaskCreateRequest {
    private List<TaskCreateRequest> tasks;
    private List<Long> assigneeIds;
    private Boolean saveAsDraft;
    private Boolean skipOnLeaveOverlap;
    private Boolean useAssigneeDepartment;
}
