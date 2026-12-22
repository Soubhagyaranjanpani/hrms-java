package com.hrms.task.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class PerformancePolicyDto {
    private Long id;
    private String name;
    private String status; // DRAFT, ACTIVE, ARCHIVED
    private Boolean isOfficial;
    private BigDecimal weightTaskCompletion;
    private BigDecimal weightOnTimeDelivery;
    private BigDecimal weightManagerQuality;
    private BigDecimal weightReportingConsistency;
    private BigDecimal weightApprovedProgress;
    private LocalDateTime approvedAt;
}
