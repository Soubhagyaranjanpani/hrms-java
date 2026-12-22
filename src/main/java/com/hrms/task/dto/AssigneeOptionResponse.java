package com.hrms.task.dto;

import lombok.Data;

@Data
public class AssigneeOptionResponse {
    private Long id;
    private String employeeCode;
    private String name;
    private String email;
    private String role;
    private Long departmentId;
    private String department;
    private Long branchId;
    private String branchName;
    private Long activeTaskCount = 0L;
}
