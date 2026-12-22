package com.hrms.task.domain;

import com.hrms.employee.domain.Employee;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Getter
@Setter
@Table(name = "performance_scoring_policies")
public class PerformanceScoringPolicy {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false, length = 30)
    private String status = "DRAFT"; // DRAFT, ACTIVE, ARCHIVED

    @Column(name = "is_official", nullable = false)
    private Boolean isOfficial = false;

    @Column(name = "weight_task_completion", nullable = false, precision = 5, scale = 2)
    private BigDecimal weightTaskCompletion = new BigDecimal("35.00");

    @Column(name = "weight_on_time_delivery", nullable = false, precision = 5, scale = 2)
    private BigDecimal weightOnTimeDelivery = new BigDecimal("25.00");

    @Column(name = "weight_manager_quality", nullable = false, precision = 5, scale = 2)
    private BigDecimal weightManagerQuality = new BigDecimal("20.00");

    @Column(name = "weight_reporting_consistency", nullable = false, precision = 5, scale = 2)
    private BigDecimal weightReportingConsistency = new BigDecimal("10.00");

    @Column(name = "weight_approved_progress", nullable = false, precision = 5, scale = 2)
    private BigDecimal weightApprovedProgress = new BigDecimal("10.00");

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by_id")
    private Employee createdBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "approved_by_id")
    private Employee approvedBy;

    @Column(name = "approved_at")
    private LocalDateTime approvedAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
