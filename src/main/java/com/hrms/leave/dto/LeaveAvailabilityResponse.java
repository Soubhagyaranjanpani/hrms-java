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
public class LeaveAvailabilityResponse {
    private Long leaveId;
    private Long employeeId;
    private String employeeName;
    private String employeeCode;
    private String leaveType;
    private LocalDate startDate;
    private LocalDate endDate;
    private Double totalDays;
    private Boolean isHalfDay;
    private HalfDaySession halfDaySession;
    private String summaryLabel;
}
