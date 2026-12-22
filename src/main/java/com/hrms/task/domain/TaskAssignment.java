package com.hrms.task.domain;

import com.hrms.employee.domain.Employee;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Getter
@Setter
@Table(name = "task_assignments")
public class TaskAssignment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "task_id", nullable = false)
    private Task task;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assignee_id", nullable = false)
    private Employee assignee;

    @Column(name = "is_primary", nullable = false)
    private Boolean isPrimary = false;

    @Column(name = "is_active", nullable = false)
    private Boolean isActive = true;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_by_id")
    private Employee assignedBy;

    @Column(name = "assigned_at", nullable = false)
    private LocalDateTime assignedAt;

    private LocalDateTime unassignedAt;

    @Column(name = "progress_percent", nullable = false)
    private Integer progressPercent = 0;

    @Column(name = "reported_progress", nullable = false)
    private Integer reportedProgress = 0;

    @Column(name = "approved_progress", nullable = false)
    private Integer approvedProgress = 0;

    @Column(name = "allocation_weight", nullable = false, precision = 5, scale = 2)
    private java.math.BigDecimal allocationWeight = new java.math.BigDecimal("100.00");

    @Version
    private Long version = 0L;

    @Column(name = "assignment_status", nullable = false, length = 40)
    private String assignmentStatus = "PENDING_APPROVAL";

    @Column(name = "assignment_role", length = 40)
    private String assignmentRole = "ASSIGNEE";

    private LocalDateTime acceptedAt;
    private LocalDateTime completedAt;
    @Column(name = "original_due_date")
    private LocalDateTime originalDueDate;
    @Column(name = "effective_due_date")
    private LocalDateTime effectiveDueDate;
    @Column(name = "planned_working_hours")
    private Double plannedWorkingHours;
    @Column(name = "leave_extension_hours")
    private Double leaveExtensionHours = 0.0;
    @Column(name = "extension_reason", length = 500)
    private String extensionReason;
    @Column(name = "extended_at")
    private LocalDateTime extendedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
