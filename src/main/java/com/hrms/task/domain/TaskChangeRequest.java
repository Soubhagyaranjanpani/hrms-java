package com.hrms.task.domain;

import com.hrms.employee.domain.Employee;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Getter
@Setter
@Table(name = "task_change_requests")
public class TaskChangeRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne
    @JoinColumn(name = "task_id")
    private Task task;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "requested_by_id")
    private Employee requestedBy;

    @Column(name = "request_type", length = 40)
    private String requestType = "DEADLINE_EXTENSION";

    @Column(length = 1000)
    private String reason;

    @Column(name = "current_due_date")
    private LocalDateTime currentDueDate;

    private LocalDateTime requestedDeadline;

    private String status; // PENDING, APPROVED, REJECTED

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewed_by_id")
    private Employee reviewedBy;

    @Column(name = "review_comment", length = 1000)
    private String reviewComment;

    private LocalDateTime createdAt;
    private LocalDateTime resolvedAt;
}
