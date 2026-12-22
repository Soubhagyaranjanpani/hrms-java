package com.hrms.task.dto;

import lombok.Data;

import java.util.List;

@Data
public class BulkReportDeleteRequest {
    private List<Long> reportIds;
    private List<Long> submissionIds;
}
