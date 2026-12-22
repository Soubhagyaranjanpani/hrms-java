package com.hrms.availability.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CheckInEligibilityResponse {
    private boolean eligible;
    private String errorCode; // EMPLOYEE_ON_APPROVED_LEAVE, HOLIDAY, WEEKLY_OFF, BEFORE_JOINING, INACTIVE, null when eligible
    private String status; // AVAILABLE, ON_LEAVE, HALF_DAY_LEAVE, PENDING_LEAVE, HOLIDAY, WEEKLY_OFF
    private String message;
    private LocalDate date;
    private LocalDate nextWorkingDate;
    private boolean halfDayLeave;
    private String halfDaySession;
    private boolean pendingLeaveWarning;
    private double availableWorkingHours;
}
