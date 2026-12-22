package com.hrms.task.domain;

import com.hrms.employee.domain.Employee;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Getter
@Setter
@Table(name = "task_deadline_extensions")
public class TaskDeadlineExtension {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "task_id", nullable = false)
    private Task task;

    @Column(name = "assignment_id")
    private Long assignmentId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Column(name = "leave_request_id")
    private Long leaveRequestId;

    @Column(name = "previous_due_date")
    private LocalDateTime previousDueDate;

    @Column(name = "revised_due_date", nullable = false)
    private LocalDateTime revisedDueDate;

    @Column(name = "extension_hours", nullable = false)
    private Double extensionHours = 0.0;

    @Column(name = "extension_days")
    private Double extensionDays = 0.0;

    @Column(name = "extension_type", nullable = false, length = 40)
    private String extensionType = "POST_APPROVAL_LEAVE"; // ASSIGNMENT_CONFLICT, POST_APPROVAL_LEAVE, MANUAL

    @Column(name = "approval_status", nullable = false, length = 30)
    private String approvalStatus = "PENDING"; // PENDING, APPLIED, AUTO_APPLIED, DECLINED, CANCELLED

    @Column(name = "reason", length = 500)
    private String reason;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "approved_by_id")
    private Employee approvedBy;

    @Column(name = "approved_at")
    private LocalDateTime approvedAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Version
    private Long version = 0L;
}
