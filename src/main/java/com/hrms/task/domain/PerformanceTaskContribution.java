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
@Table(name = "performance_task_contributions",
       uniqueConstraints = @UniqueConstraint(name = "uk_ptc_review_task_emp",
               columnNames = {"performance_review_id", "task_id", "employee_id"}))
public class PerformanceTaskContribution {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "performance_review_id", nullable = false)
    private PerformanceReview performanceReview;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "task_id", nullable = false)
    private Task task;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assignment_id")
    private TaskAssignment assignment;

    @Column(name = "task_status", nullable = false, length = 40)
    private String taskStatus;

    @Column(name = "approved_progress", nullable = false)
    private Integer approvedProgress = 0;

    @Column(name = "allocation_weight", nullable = false, precision = 5, scale = 2)
    private BigDecimal allocationWeight = new BigDecimal("100.00");

    @Column(name = "completed_on_time")
    private Boolean completedOnTime;

    @Column(name = "completed_late", nullable = false)
    private Boolean completedLate = false;

    @Column(name = "due_date")
    private LocalDateTime dueDate;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Column(name = "actual_hours", nullable = false, precision = 8, scale = 2)
    private BigDecimal actualHours = BigDecimal.ZERO;

    @Column(name = "estimated_hours", nullable = false, precision = 8, scale = 2)
    private BigDecimal estimatedHours = BigDecimal.ZERO;

    @Column(name = "approved_reports_count", nullable = false)
    private Integer approvedReportsCount = 0;

    @Column(name = "rejected_reports_count", nullable = false)
    private Integer rejectedReportsCount = 0;

    @Column(name = "avg_quality_score", precision = 4, scale = 2)
    private BigDecimal avgQualityScore;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
