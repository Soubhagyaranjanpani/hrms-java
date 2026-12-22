package com.hrms.task.dto;

import lombok.Data;

import java.util.List;

@Data
public class BulkTaskDeleteRequest {
    private List<Long> taskIds;
    private Boolean permanent;
}
