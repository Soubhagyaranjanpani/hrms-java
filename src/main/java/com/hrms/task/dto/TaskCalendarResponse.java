package com.hrms.task.dto;

import lombok.Data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
public class TaskCalendarResponse {
    private LocalDate from;
    private LocalDate to;
    private List<TaskResponse> tasks = new ArrayList<>();
    private List<CalendarLeaveBlock> approvedLeaves = new ArrayList<>();
    private List<CalendarHoliday> holidays = new ArrayList<>();
    private List<LocalDate> weeklyOffDates = new ArrayList<>();
    private List<TaskDeadlineExtensionDto> pendingExtensions = new ArrayList<>();

    @Data
    public static class CalendarLeaveBlock {
        private Long employeeId;
        private String employeeName;
        private LocalDate startDate;
        private LocalDate endDate;
        private Boolean halfDay;
        private String leaveType; // sanitized — never expose private leave reason
    }

    @Data
    public static class CalendarHoliday {
        private Long id;
        private String name;
        private LocalDate date;
    }
}
