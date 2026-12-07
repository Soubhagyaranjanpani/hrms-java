package com.hrms.employee.application;

import com.hrms.common.dto.response.ApiResponse;
import com.hrms.common.utils.ResponseUtils;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.domain.EmployeeGrade;
import com.hrms.employee.dto.EmployeeUpdateReq;
import com.hrms.employee.infrastructure.EmployeeGradeRepository;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.master.infrastructure.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional
public class UpdateEmployeeUseCase {

    private final EmployeeRepository employeeRepository;
    private final RoleRepository roleRepository;
    private final DepartmentRepository departmentRepository;
    private final BranchRepository branchRepository;
    private final DesignationRepository designationRepository;
    private final EmployeeGradeRepository gradeRepo;

    public ApiResponse<String> execute(Long id, EmployeeUpdateReq req) {

        log.info("Updating employee ID: {}", id);

        Employee emp = employeeRepository.findById(id).orElse(null);

        if (emp == null || Boolean.TRUE.equals(emp.getIsDeleted())) {
            return ResponseUtils.createFailureResponse("Employee not found", null, "Employee not found", 404);
        }

        // Name
        if (req.getName() != null && !req.getName().trim().isEmpty()) {
            String[] parts = req.getName().trim().split("\\s+", 2);
            emp.setFirstName(parts[0]);
            emp.setLastName(parts.length > 1 ? parts[1] : null);
        } else {
            if (req.getFirstName() != null) emp.setFirstName(req.getFirstName());
            if (req.getLastName() != null) emp.setLastName(req.getLastName());
        }

        // Basic
        if (req.getPhone() != null) emp.setPhone(req.getPhone());
        if (req.getAddress() != null) emp.setAddress(req.getAddress());
        if (req.getProfilePicture() != null) emp.setProfilePicture(req.getProfilePicture());
        if (req.getJoiningDate() != null) emp.setJoiningDate(req.getJoiningDate());
        if (req.getIsActive() != null) emp.setIsActive(req.getIsActive());

        // Bank / statutory
        if (req.getBankAccount() != null) emp.setBankAccount(req.getBankAccount());
        if (req.getUan() != null) emp.setUan(req.getUan());
        if (req.getPan() != null) emp.setPan(req.getPan());

        // Family
        if (req.getMarriedStatus() != null) emp.setMarriedStatus(req.getMarriedStatus());
        if (req.getFatherName() != null) emp.setFatherName(req.getFatherName());
        if (req.getMotherName() != null) emp.setMotherName(req.getMotherName());

        if (req.getChildrenNames() != null) {
            emp.setChildrenNames(req.getChildrenNames().stream()
                    .filter(n -> n != null && !n.trim().isEmpty())
                    .map(String::trim)
                    .collect(Collectors.toList()));
            if (req.getChildrenCount() == null) {
                emp.setChildrenCount(emp.getChildrenNames().size());
            }
        }
        if (req.getChildrenCount() != null) emp.setChildrenCount(req.getChildrenCount());

        // Qualification / Experience / Nominee (bheji gayi list hi final hogi)
        if (req.getQualifications() != null) emp.setQualifications(new ArrayList<>(req.getQualifications()));
        if (req.getExperiences() != null) emp.setExperiences(new ArrayList<>(req.getExperiences()));
        if (req.getNomineeList() != null) emp.setNominees(new ArrayList<>(req.getNomineeList()));

        // Grade
        if (req.getGradeId() != null) {
            EmployeeGrade grade = gradeRepo.findById(req.getGradeId())
                    .orElseThrow(() -> new RuntimeException("Grade not found with ID: " + req.getGradeId()));
            emp.setGrade(grade);
        }

        // Role / Department / Branch / Designation / Manager
        if (req.getRoleId() != null) {
            emp.setRole(roleRepository.findById(req.getRoleId())
                    .orElseThrow(() -> new RuntimeException("Role not found with ID: " + req.getRoleId())));
        }
        if (req.getDepartmentId() != null) {
            emp.setDepartment(departmentRepository.findById(req.getDepartmentId())
                    .orElseThrow(() -> new RuntimeException("Department not found with ID: " + req.getDepartmentId())));
        }
        if (req.getBranchId() != null) {
            emp.setBranch(branchRepository.findById(req.getBranchId())
                    .orElseThrow(() -> new RuntimeException("Branch not found with ID: " + req.getBranchId())));
        }
        if (req.getDesignationId() != null) {
            emp.setDesignation(designationRepository.findById(req.getDesignationId())
                    .orElseThrow(() -> new RuntimeException("Designation not found with ID: " + req.getDesignationId())));
        }
        if (req.getManagerId() != null) {
            emp.setManager(employeeRepository.findById(req.getManagerId()).orElse(null));
        }

        Employee savedEmp = employeeRepository.save(emp);
        log.info("Employee {} updated successfully", savedEmp.getId());

        return ResponseUtils.createSuccessResponse("Employee updated successfully", null);
    }
}