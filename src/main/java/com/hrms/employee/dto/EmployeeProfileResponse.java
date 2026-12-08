package com.hrms.employee.dto;



import lombok.Data;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
public class EmployeeProfileResponse {
    private Long id;
    private String name;
    private String email;
    private String phone;
    private String roleName;
    private String departmentName;
    private String branchName;
    private LocalDate joiningDate;
    private String address;
    private String profilePicture;
    private LocalDateTime lastLogin;
    // ADD these fields to your existing EmployeeProfileResponse.java
    private Long gradeId;
    private String gradeName;
    private String gradeCode;
    private Double gradePay;
    private String bankAccount;
    private String uan;
    private String pan;
    private String designation;
    private String serviceBookNo;
    private String employeeCode;
    private Long departmentId;
    private Long branchId;
    private Long managerId;
    private String managerName;
}
