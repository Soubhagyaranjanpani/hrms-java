package com.hrms.leave.dto;

import com.hrms.leave.domain.enums.HalfDaySession;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LeaveTaskOverlapResponse {
    private Long taskId;
    private String taskTitle;
    private String taskStatus;
    private LocalDate taskStartDate;
    private LocalDate taskDueDate;
    private Long employeeId;
    private String employeeName;
    private String employeeCode;
    private Long leaveId;
    private String leaveType;
    private LocalDate leaveStartDate;
    private LocalDate leaveEndDate;
    private Boolean isHalfDay;
    private HalfDaySession halfDaySession;
}
