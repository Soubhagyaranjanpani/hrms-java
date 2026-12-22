package com.hrms.task.dto;

import lombok.Data;

import java.util.List;

@Data
public class BulkTaskAssignRequest {
    private String assignmentMode; // INDIVIDUAL (default when assignments present), ALL_TO_ALL, SHARED
    private List<Long> taskIds;
    private List<Long> assigneeIds;
    private List<TaskAssignmentMapping> assignments;
    private Boolean skipOnLeaveOverlap;

    @Data
    public static class TaskAssignmentMapping {
        private Long taskId;
        private List<Long> assigneeIds;
        private Boolean sharedTask; // if true and multiple assignees, keep single task with multiple task_assignments
    }
}
