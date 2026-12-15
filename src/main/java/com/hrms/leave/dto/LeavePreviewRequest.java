package com.hrms.leave.dto;

import com.hrms.leave.domain.enums.HalfDaySession;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class LeavePreviewRequest {
    private Long leaveTypeId;
    private LocalDate startDate;
    private LocalDate endDate;
    private Boolean isHalfDay;
    private HalfDaySession halfDaySession;
}
