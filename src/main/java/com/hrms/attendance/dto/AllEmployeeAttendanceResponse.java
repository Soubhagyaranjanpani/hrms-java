package com.hrms.attendance.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AllEmployeeAttendanceResponse {
    private Long id;
    private Long employeeId;
    private String employeeCode;
    private String employeeName;
    private String roleName;
    private Long departmentId;
    private String departmentName;
    private Long branchId;
    private String branchName;
    private LocalDate date;
    private LocalTime checkIn;
    private LocalTime checkOut;
    private Double workingHours;
    private Double overtimeHours;
    private String status;
    private String holidayName;
    private Boolean isLate;
    private Boolean isEarlyExit;
    private Long lateMinutes;
    private String lateBy;
    private String shiftName;
    private Boolean isManualEntry;
    private Boolean onSite;
}
