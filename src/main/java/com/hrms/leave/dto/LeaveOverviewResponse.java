package com.hrms.leave.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LeaveOverviewResponse {
    private List<LeaveResponse> items;
    private int page;
    private int size;
    private long totalElements;
    private int totalPages;
    private LeaveStats summary;
    private long missingApproverCount;
}
