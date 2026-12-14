package com.hrms.leave.dto;

import lombok.Data;

@Data
public class LeaveStats {
    private long pending;
    private long approved;
    private long rejected;
    private long total;
    private long pendingManager;
    private long pendingHr;
    private long cancelled;
}
