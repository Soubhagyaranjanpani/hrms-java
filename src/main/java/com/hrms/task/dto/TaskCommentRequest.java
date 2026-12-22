package com.hrms.task.dto;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class TaskCommentRequest {
    private String comment;
    private Long parentCommentId;
}
