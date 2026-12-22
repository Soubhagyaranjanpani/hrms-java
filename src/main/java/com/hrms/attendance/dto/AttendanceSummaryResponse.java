package com.hrms.attendance.dto;

import lombok.Data;

@Data
public class AttendanceSummaryResponse {

    private int presentDays;
    private int regularPresentDays;
    private int clientSitePresentDays;
    private int absentDays;
    private int leaveDays;
    private int halfDays;

    private int totalCalendarDays;
    private int workingDays;
    private int elapsedWorkingDays;
    private int weeklyOffs;
    private int holidays;
    private int lateArrivals;
    private int earlyExits;

    private double totalWorkingHours;
    private double overtimeHours;
    private double attendancePercentage;
}
