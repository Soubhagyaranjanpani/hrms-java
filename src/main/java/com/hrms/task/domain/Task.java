package com.hrms.task.domain;

import com.hrms.employee.domain.Employee;
import com.hrms.master.domain.Branch;
import com.hrms.master.domain.Department;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.List;

@Entity
@Getter
@Setter
@Table(name = "tasks")
public class Task {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "task_code", length = 50)
    private String taskCode;

    private String title;

    @Column(length = 1000)
    private String description;

    @Column(columnDefinition = "TEXT")
    private String note;

    @Enumerated(EnumType.STRING)
    private TaskPriority priority;   // LOW, MEDIUM, HIGH, CRITICAL

    @Enumerated(EnumType.STRING)
    private TaskStatus status = TaskStatus.PENDING_APPROVAL;

    private Integer progress = 0;

    @Column(name = "reported_progress", nullable = false)
    private Integer reportedProgress = 0;

    @Column(name = "approved_progress", nullable = false)
    private Integer approvedProgress = 0;

    @Column(precision = 6, scale = 2)
    private java.math.BigDecimal weight = java.math.BigDecimal.ONE;

    @Column(name = "is_mandatory")
    private Boolean isMandatory = true;

    @ManyToOne
    @JoinColumn(name = "assigned_to_id")
    private Employee assignedTo;

    @ManyToOne
    @JoinColumn(name = "assigned_by_id")
    private Employee assignedBy;

    @ManyToOne
    @JoinColumn(name = "department_id")
    private Department department;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "branch_id")
    private Branch branch;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_task_id")
    private Task parentTask;

    @OneToMany(mappedBy = "parentTask", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    private List<Task> subtasks;

    private LocalDateTime startDate;
    private LocalDateTime dueDate;

    @Column(name = "original_due_date")
    private LocalDateTime originalDueDate;

    @Column(name = "effective_due_date")
    private LocalDateTime effectiveDueDate;

    @Column(name = "planned_working_hours")
    private Double plannedWorkingHours;

    @Column(name = "leave_extension_hours")
    private Double leaveExtensionHours = 0.0;

    @Column(name = "actual_completion_date")
    private LocalDateTime actualCompletionDate;

    @Column(name = "extension_reason", length = 500)
    private String extensionReason;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "extended_by")
    private Employee extendedBy;

    @Column(name = "extended_at")
    private LocalDateTime extendedAt;

    private Integer estimatedHours;
    private Integer actualHours;

    private String effort;
    private String tags;

    private Integer depth = 0;

    @Column(name = "position")
    private Double position = 0.0;

    @Column(name = "is_draft")
    private Boolean isDraft = false;

    private Boolean isActive = true;
    private Boolean isDeleted = false;

    @Column(name = "is_archived")
    private Boolean isArchived = false;

    private LocalDateTime acceptedAt;
    private LocalDateTime submittedAt;
    private LocalDateTime completedAt;
    private LocalDateTime publishedAt;
    private LocalDateTime archivedAt;
    private LocalDateTime deletedAt;

    @Column(name = "reopened_count")
    private Integer reopenedCount = 0;

    @Column(name = "last_reopened_at")
    private LocalDateTime lastReopenedAt;

    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;

    @Column(name = "cancel_reason", length = 500)
    private String cancelReason;

    @Column(name = "completed_late")
    private Boolean completedLate = false;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "deleted_by")
    private Employee deletedBy;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    @Version
    private Long version = 0L;
}
