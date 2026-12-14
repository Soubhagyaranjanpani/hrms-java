package com.hrms.leave.dto;

import com.hrms.leave.domain.enums.HalfDaySession;
import com.hrms.leave.domain.enums.LeaveStatus;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class LeaveResponse {

    private Long leaveId;
    private String employeeName;
    private String leaveType;
    private LocalDate startDate;
    private LocalDate endDate;
    private Double totalDays;
    private LeaveStatus status;

    private Long employeeId;
    private String employeeCode;
    private Long leaveTypeId;
    private Boolean isHalfDay;
    private HalfDaySession halfDaySession;
    private String reason;
    private String rejectionReason;
    private LocalDateTime appliedOn;
    private LocalDateTime lastDecisionOn;
    private Integer currentApprovalLevel;
    private Long currentApproverId;
    private String currentApproverName;
    private Long departmentId;
    private String departmentName;
    private Long branchId;
    private String branchName;
    private Double remainingBalance;
    private Boolean canAct;

    public LeaveResponse(Long leaveId,
                         String employeeName,
                         String leaveType,
                         LocalDate startDate,
                         LocalDate endDate,
                         Double totalDays,
                         LeaveStatus status) {

        this.leaveId = leaveId;
        this.employeeName = employeeName;
        this.leaveType = leaveType;
        this.startDate = startDate;
        this.endDate = endDate;
        this.totalDays = totalDays;
        this.status = status;
    }
}
