package com.hrms.Recuirment.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InterviewPanelResponse {
    private Long id;
    private String panelCode;
    private String panelName;
    private String status;
    private String lastChangeBy;
    private LocalDateTime lastChangeAt;

    // Department
    private Long departmentId;
    private String departmentName;

    // Primary Interviewer
    private Long primaryInterviewerId;
    private String primaryInterviewerName;

    // Secondary Interviewer
    private Long secondaryInterviewerId;
    private String secondaryInterviewerName;

    // Panel Members
    private List<Long> panelMembersIds;
    private List<String> panelMembersNames;
}