package com.hrms.task.domain;

import com.hrms.employee.domain.Employee;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Getter
@Setter
@Table(name = "performance_reviews")
public class PerformanceReview {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne
    @JoinColumn(name = "employee_id")
    private Employee employee;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewer_id")
    private Employee reviewer;

    private Double rating;           // e.g. 4.8 (out of 5.0), null when insufficient data

    private Integer totalGoals;
    private Integer achievedGoals;

    private String improvementPercent; // e.g. "+12%"

    // Outstanding, Excellent, Great, Good, Satisfactory, Pending Data
    private String status;

    private String reviewCycle;      // e.g. "Q1 2026" or "2026-12"

    @Column(name = "period_start")
    private LocalDate periodStart;

    @Column(name = "period_end")
    private LocalDate periodEnd;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "scoring_policy_id")
    private PerformanceScoringPolicy scoringPolicy;

    @Column(name = "is_finalized", nullable = false)
    private Boolean isFinalized = false;

    @Column(name = "finalized_at")
    private LocalDateTime finalizedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "finalized_by_id")
    private Employee finalizedBy;

    @Column(name = "total_assigned_tasks", nullable = false)
    private Integer totalAssignedTasks = 0;

    @Column(name = "eligible_tasks", nullable = false)
    private Integer eligibleTasks = 0;

    @Column(name = "completed_tasks", nullable = false)
    private Integer completedTasks = 0;

    @Column(name = "pending_tasks", nullable = false)
    private Integer pendingTasks = 0;

    @Column(name = "overdue_tasks", nullable = false)
    private Integer overdueTasks = 0;

    @Column(name = "on_time_completed_tasks", nullable = false)
    private Integer onTimeCompletedTasks = 0;

    @Column(name = "late_completed_tasks", nullable = false)
    private Integer lateCompletedTasks = 0;

    @Column(name = "task_completion_rate", precision = 5, scale = 2)
    private BigDecimal taskCompletionRate;

    @Column(name = "on_time_delivery_rate", precision = 5, scale = 2)
    private BigDecimal onTimeDeliveryRate;

    @Column(name = "avg_approved_progress", precision = 5, scale = 2)
    private BigDecimal avgApprovedProgress;

    @Column(name = "report_approval_rate", precision = 5, scale = 2)
    private BigDecimal reportApprovalRate;

    @Column(name = "reporting_consistency_rate", precision = 5, scale = 2)
    private BigDecimal reportingConsistencyRate;

    @Column(name = "daily_reports_submitted", nullable = false)
    private Integer dailyReportsSubmitted = 0;

    @Column(name = "daily_reports_approved", nullable = false)
    private Integer dailyReportsApproved = 0;

    @Column(name = "revision_requests_count", nullable = false)
    private Integer revisionRequestsCount = 0;

    @Column(name = "manager_quality_rating", precision = 4, scale = 2)
    private BigDecimal managerQualityRating;

    @Column(name = "actual_hours", precision = 8, scale = 2, nullable = false)
    private BigDecimal actualHours = BigDecimal.ZERO;

    @Column(name = "estimated_hours", precision = 8, scale = 2, nullable = false)
    private BigDecimal estimatedHours = BigDecimal.ZERO;

    @Column(name = "composite_score", precision = 5, scale = 2)
    private BigDecimal compositeScore;

    @Column(name = "calculation_status", length = 40, nullable = false)
    private String calculationStatus = "PENDING_DATA";

    @Column(name = "manager_feedback", columnDefinition = "TEXT")
    private String managerFeedback;

    private Boolean isDeleted = false;

    private LocalDateTime reviewedAt;
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Version
    private Long version = 0L;
}
