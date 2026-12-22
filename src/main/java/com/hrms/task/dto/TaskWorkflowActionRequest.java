package com.hrms.task.dto;

import lombok.Data;

@Data
public class TaskWorkflowActionRequest {
    private String reason;
    private String comment;
    private Integer progress;
    private Long assigneeId;
    private ListIds assigneeIdsWrapper;
    private java.util.List<Long> assigneeIds;
    private Boolean sharedTask;
    private Boolean skipOnLeaveOverlap;

    @Data
    public static class ListIds {
        private java.util.List<Long> ids;
    }
}
