package com.hrms.task.dto;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Getter
@Setter
public class TaskProgressItemDto {
    private Long id;
    private String taskCode;
    private String title;
    private String status;
    private String lifecycleState;
    private String priority;

    private Long assignedToId;
    private String assignedToName;
    private Long assignedById;
    private String assignedByName;
    private Long managerId;
    private String managerName;
    private Long departmentId;
    private String departmentName;
    private Long branchId;
    private String branchName;

    private Long parentTaskId;
    private String parentTaskTitle;
    private int subtaskCount;
    private int completedSubtaskCount;

    private int approvedProgress;
    private int reportedProgress;
    private BigDecimal weight;

    private LocalDateTime startDate;
    private LocalDateTime dueDate;
    private LocalDateTime completedAt;
    private LocalDateTime updatedAt;
    private boolean overdue;
    private boolean archived;

    private int totalReportsCount;
    private int pendingReportsCount;
    private int approvedReportsCount;
    private int rejectedReportsCount;
    private String latestReportStatus;
    private LocalDate latestReportDate;

    private List<TaskAssigneeDto> assignees;
}
