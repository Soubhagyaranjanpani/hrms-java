package com.hrms.task.dto;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class LeaveOverlapCheckResponse {
    private Long employeeId;
    private String employeeName;
    private LocalDate originalStartDate;
    private LocalDate originalEndDate;
    private int totalScheduledWorkingDays;
    private int totalCalendarDays;
    private int weekendDays;
    private int holidayDays;
    private double approvedLeaveDays;
    private int availableWorkingDays;
    private double plannedWorkingHours;
    private double leaveOverlapHours;
    private double availableWorkingHours;
    private boolean hasOverlap;
    private boolean autoExtensionEnabled;
    private LocalDate suggestedDeadline;
    private LocalDateTime suggestedDueDateTime;
    private String shiftName;
    private double shiftDurationHours;
    private String summaryMessage;
    private List<LeaveSegment> leaveSegments = new ArrayList<>();

    @Data
    public static class LeaveSegment {
        private Long leaveId;
        private String leaveType;
        private LocalDate startDate;
        private LocalDate endDate;
        private boolean halfDay;
        private String halfDaySession;
        private double overlappingWorkingDays;
        private double overlappingHours;
    }
}
