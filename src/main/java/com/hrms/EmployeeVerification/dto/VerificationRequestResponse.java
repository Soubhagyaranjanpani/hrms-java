package com.hrms.EmployeeVerification.dto;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Data
public class VerificationRequestResponse {
    private Long id;
    private Long employeeId;
    private String submittedBy;
    private String submittedByName;
    private String employeeCode;
    private String roleName;
    private Long departmentId;
    private String department;
    private Long branchId;
    private String branch;
    private Long managerId;

    private String clientName;
    private String projectName;
    private String siteLocation;
    private String contactPerson;
    private String purposeDescription;
    private List<LocalDate> dates;
    private Integer totalDays;

    private String status;
    private String rejectionReason;
    private String reviewedBy;
    private LocalDateTime reviewedAt;
    private LocalDateTime submittedAt;
}
