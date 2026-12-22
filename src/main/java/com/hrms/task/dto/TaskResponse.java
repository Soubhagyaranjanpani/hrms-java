package com.hrms.task.dto;

import lombok.Data;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Data
public class TaskResponse {
    private Long id;
    private String taskCode;
    private String title;
    private String description;
    private String note;
    private String status;
    private String lifecycleState;
    private String priority;
    private Integer progress;
    private Integer reportedProgress;
    private Integer approvedProgress;
    private java.math.BigDecimal weight;
    private Boolean isMandatory;
    private String effort;
    private String tags;

    private String assignedTo;
    private Long assignedToId;
    private String assignedBy;
    private Long assignedById;
    private String createdByName;

    private String department;
    private Long departmentId;

    private Long branchId;
    private String branchName;

    private LocalDateTime dueDate;
    private LocalDateTime originalDueDate;
    private LocalDateTime effectiveDueDate;
    private Double plannedWorkingHours;
    private Double leaveExtensionHours;
    private String extensionReason;
    private LocalDateTime extendedAt;
    private Boolean deadlineExtended;
    private LocalDateTime startDate;
    private LocalDateTime acceptedAt;
    private LocalDateTime submittedAt;
    private LocalDateTime completedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    private Integer estimatedHours;
    private Integer actualHours;

    private Long parentTaskId;
    private String parentTaskTitle;
    private Integer depth;

    private Long version;
    private Boolean isDraft;
    private Boolean isDeleted;
    private Boolean overdue;
    private Boolean completedLate;
    private Integer reopenedCount;
    private LocalDateTime lastReopenedAt;
    private LocalDateTime cancelledAt;
    private String cancelReason;

    private Integer subtaskCount;
    private Integer completedSubtaskCount;
    private Integer commentCount;

    private List<TaskAssigneeDto> assignees;
    private List<CommentResponse> comments;
    private List<TaskResponse> subtasks;
    private ChangeRequestResponse changeRequest;

    private Boolean hasApprovedLeaveOverlap;
    private Double approvedLeaveOverlapDays;
    private String approvedLeaveOverlapSummary;
    private List<LocalDate> approvedLeaveOverlapDates;
}
