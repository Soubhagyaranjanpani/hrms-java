package com.hrms.task.dto;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class TaskAssigneeDto {
    private Long employeeId;
    private String employeeCode;
    private String name;
    private String email;
    private String role;
    private String department;
    private Boolean primary;
    private String assignmentStatus;
    private Integer progressPercent;
    private Integer reportedProgress;
    private Integer approvedProgress;
    private BigDecimal allocationWeight;
    private LocalDateTime assignedAt;
    private LocalDateTime acceptedAt;

    public TaskAssigneeDto(
            Long employeeId,
            String employeeCode,
            String name,
            String email,
            String role,
            String department,
            Boolean primary,
            String assignmentStatus,
            Integer progressPercent,
            LocalDateTime assignedAt,
            LocalDateTime acceptedAt) {
        this.employeeId = employeeId;
        this.employeeCode = employeeCode;
        this.name = name;
        this.email = email;
        this.role = role;
        this.department = department;
        this.primary = primary;
        this.assignmentStatus = assignmentStatus;
        this.progressPercent = progressPercent;
        this.approvedProgress = progressPercent;
        this.reportedProgress = progressPercent;
        this.allocationWeight = new BigDecimal("100.00");
        this.assignedAt = assignedAt;
        this.acceptedAt = acceptedAt;
    }
}
