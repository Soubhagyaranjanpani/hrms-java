package com.hrms.employee.dto;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class EmployeeProfileResponse {

    private Long id;
    private String employeeCode;
    private String name;
    private String email;
    private String phone;
    private String address;
    private String profilePicture;
    private LocalDate joiningDate;
    private LocalDateTime lastLogin;
    private Boolean isActive;

    // ── Role / Work details ──
    private Long roleId;
    private String roleName;

    private Long departmentId;
    private String departmentName;

    private Long branchId;
    private String branchName;

    private Long designationId;
    private String designation;

    private Long managerId;
    private String managerName;

    private Long gradeId;
    private String gradeName;
    private String gradeCode;
    private Double gradePay;

    // ── Bank / statutory ──
    private String bankAccount;
    private String uan;
    private String pan;
    private String serviceBookNo;

    // ── Family ──
    private String marriedStatus;
    private Integer childrenCount;
    private List<String> childrenNames = new ArrayList<>();
    private String fatherName;
    private String motherName;

    // ── Qualification / Experience / Nominee ──
    private List<QualificationDto> qualifications = new ArrayList<>();
    private List<ExperienceDto> experiences = new ArrayList<>();
    private List<NomineeDto> nomineeList = new ArrayList<>();
}
