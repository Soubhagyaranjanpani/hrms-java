package com.hrms.leave.dto;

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
public class EmployeeLeaveBalanceSummaryResponse {
    private Long employeeId;
    private String employeeName;
    private String employeeCode;
    private String email;
    private String phone;
    private String designationName;
    private LocalDate joiningDate;
    private Long departmentId;
    private String departmentName;
    private Long branchId;
    private String branchName;
    private Long reportingManagerId;
    private String reportingManagerName;
    private Integer year;
    private List<LeaveBalanceResponse> balances;
}
