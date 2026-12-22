package com.hrms.availability.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EmployeeAvailabilityResponse {
    private Long employeeId;
    private String employeeName;
    private LocalDate startDate;
    private LocalDate endDate;
    private boolean available;
    private String status; // AVAILABLE, ON_LEAVE, HALF_DAY_LEAVE, PENDING_LEAVE, HOLIDAY, WEEKLY_OFF, INACTIVE, BEFORE_JOINING
    private boolean onApprovedLeave;
    private boolean halfDayLeave;
    private String halfDaySession;
    private boolean pendingLeave;
    private boolean holiday;
    private boolean weeklyOff;
    private double availableWorkingHours;
    private double dailyShiftHours;
    private String shiftName;
    private LocalDate nextWorkingDate;
    private List<DayAvailability> calendar;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DayAvailability {
        private LocalDate date;
        private String status;
        private boolean available;
        private boolean onApprovedLeave;
        private boolean halfDayLeave;
        private String halfDaySession;
        private boolean pendingLeave;
        private boolean holiday;
        private boolean weeklyOff;
        private double availableWorkingHours;
    }
}
