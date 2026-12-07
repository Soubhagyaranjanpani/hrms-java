package com.hrms.employee.application;

import com.hrms.common.dto.response.ApiResponse;
import com.hrms.common.utils.ResponseUtils;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.dto.EmployeeProfileResponse;
import com.hrms.employee.infrastructure.EmployeeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;

@Service
@RequiredArgsConstructor
public class GetEmployeeProfileUseCase {

    private final EmployeeRepository employeeRepository;

    // LAZY fields (branch, grade, designation) ke liye transaction zaroori hai
    @Transactional(readOnly = true)
    public ApiResponse<EmployeeProfileResponse> execute(String username) {

        Employee emp = employeeRepository.findByEmail(username)
                .orElseThrow(() -> new RuntimeException("Employee not found"));

        EmployeeProfileResponse res = new EmployeeProfileResponse();

        // ── Basic ──
        res.setId(emp.getId());
        res.setEmployeeCode(emp.getEmployeeCode());
        res.setName(emp.getFullName());
        res.setEmail(emp.getEmail());
        res.setPhone(emp.getPhone());
        res.setAddress(emp.getAddress());
        res.setProfilePicture(emp.getProfilePicture());
        res.setJoiningDate(emp.getJoiningDate());
        res.setLastLogin(emp.getLastLogin());
        res.setIsActive(emp.getIsActive());

        // ── Role / Work details ──
        if (emp.getRole() != null) {
            res.setRoleId(emp.getRole().getId());
            res.setRoleName(emp.getRole().getName());
        }
        if (emp.getDepartment() != null) {
            res.setDepartmentId(emp.getDepartment().getId());
            res.setDepartmentName(emp.getDepartment().getName());
        }
        if (emp.getBranch() != null) {
            res.setBranchId(emp.getBranch().getId());
            res.setBranchName(emp.getBranch().getName());
        }
        if (emp.getDesignation() != null) {
            res.setDesignationId(emp.getDesignation().getId());
            res.setDesignation(emp.getDesignation().getName());
        }
        if (emp.getGrade() != null) {
            res.setGradeId(emp.getGrade().getId());
            res.setGradeName(emp.getGrade().getName());
            res.setGradeCode(emp.getGrade().getCode());
            res.setGradePay(emp.getGrade().getGradePay());
        }

        // ── Bank / statutory ──
        res.setBankAccount(emp.getBankAccount());
        res.setUan(emp.getUan());
        res.setPan(emp.getPan());
        res.setServiceBookNo(emp.getServiceBookNo());

        // ── Family ──
        res.setMarriedStatus(emp.getMarriedStatus());
        res.setChildrenCount(emp.getChildrenCount());
        res.setChildrenNames(emp.getChildrenNames() != null
                ? new ArrayList<>(emp.getChildrenNames()) : new ArrayList<>());
        res.setFatherName(emp.getFatherName());
        res.setMotherName(emp.getMotherName());

        // ── Qualification / Experience / Nominee ──
        res.setQualifications(emp.getQualifications() != null
                ? new ArrayList<>(emp.getQualifications()) : new ArrayList<>());
        res.setExperiences(emp.getExperiences() != null
                ? new ArrayList<>(emp.getExperiences()) : new ArrayList<>());
        res.setNomineeList(emp.getNominees() != null
                ? new ArrayList<>(emp.getNominees()) : new ArrayList<>());

        return ResponseUtils.createSuccessResponse(res, null);
    }
}