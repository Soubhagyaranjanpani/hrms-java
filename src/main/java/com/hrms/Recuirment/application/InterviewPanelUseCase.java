package com.hrms.Recuirment.application;

import com.hrms.Recuirment.domain.InterviewPanel;
import com.hrms.Recuirment.dto.InterviewPanelCreateReq;
import com.hrms.Recuirment.dto.InterviewPanelResponse;
import com.hrms.Recuirment.infrastructure.InterviewPanelRepository;
import com.hrms.common.utils.CurrentUser;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.master.domain.Department;
import com.hrms.master.infrastructure.DepartmentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class InterviewPanelUseCase {

    @Autowired
    private final InterviewPanelRepository interviewPanelRepository;
    @Autowired
    private final DepartmentRepository departmentRepository;
    @Autowired
    private final EmployeeRepository employeeRepository;
    @Autowired
    private final CurrentUser currentUser;

    public String createPanel(InterviewPanelCreateReq createReq) {
        Department department = departmentRepository.findById(createReq.getDepartmentId())
                .orElseThrow(() -> new RuntimeException("Department not found"));

        Employee primaryInterviewer = employeeRepository.findById(createReq.getPrimaryInterviewerId())
                .orElseThrow(() -> new RuntimeException("Primary interviewer not found"));

        Employee secondaryInterviewer = null;
        if (createReq.getSecondaryInterviewerId() != null) {
            secondaryInterviewer = employeeRepository.findById(createReq.getSecondaryInterviewerId())
                    .orElseThrow(() -> new RuntimeException("Secondary interviewer not found"));
        }

        List<Employee> panelMembers = new ArrayList<>();
        if (createReq.getPanelMembersIds() != null && !createReq.getPanelMembersIds().isEmpty()) {
            panelMembers = employeeRepository.findAllById(createReq.getPanelMembersIds());
            if (panelMembers.size() != createReq.getPanelMembersIds().size()) {
                throw new RuntimeException("One or more panel members not found");
            }
        }

        InterviewPanel entity = new InterviewPanel();
        entity.setPanelCode(createReq.getPanelCode());
        entity.setPanelName(createReq.getPanelName());
        entity.setStatus("y");
        entity.setDepartment(department);
        entity.setPrimaryInterviewer(primaryInterviewer);
        entity.setSecondaryInterviewer(secondaryInterviewer);
        entity.setPanelMembers(panelMembers);

        try {
            if (currentUser != null && currentUser.getEmployee() != null) {
                entity.setCreatedBy(currentUser.getEmployee().getFirstName());
            }
        } catch (Exception ignored) {
            entity.setCreatedBy("system");
        }

        interviewPanelRepository.save(entity);
        return "create successfully";
    }

    @Transactional(readOnly = true)
    public List<InterviewPanelResponse> getInterviewPanel() {
        return interviewPanelRepository.findAll()
                .stream()
                .map(this::todto)
                .toList();
    }

    public String updateStatusById(Long id) {
        Optional<InterviewPanel> optionalData = interviewPanelRepository.findById(id);
        if (optionalData.isPresent()) {
            InterviewPanel existingData = optionalData.get();
            if ("y".equalsIgnoreCase(existingData.getStatus())) {
                existingData.setStatus("n");
            } else {
                existingData.setStatus("y");
            }
            interviewPanelRepository.save(existingData);
            return "update status successfully";
        }
        return "interview panel not found";
    }

    public InterviewPanelResponse updateById(Long id, InterviewPanelCreateReq updatedData) {
        InterviewPanel existingData = interviewPanelRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Interview Panel not found with id: " + id));

        existingData.setPanelCode(updatedData.getPanelCode());
        existingData.setPanelName(updatedData.getPanelName());

        Department department = departmentRepository.findById(updatedData.getDepartmentId())
                .orElseThrow(() -> new RuntimeException("Department not found with id: " + updatedData.getDepartmentId()));
        existingData.setDepartment(department);

        Employee primaryInterviewer = employeeRepository.findById(updatedData.getPrimaryInterviewerId())
                .orElseThrow(() -> new RuntimeException("Primary interviewer not found with id: " + updatedData.getPrimaryInterviewerId()));
        existingData.setPrimaryInterviewer(primaryInterviewer);

        if (updatedData.getSecondaryInterviewerId() != null) {
            Employee secondaryInterviewer = employeeRepository.findById(updatedData.getSecondaryInterviewerId())
                    .orElseThrow(() -> new RuntimeException("Secondary interviewer not found with id: " + updatedData.getSecondaryInterviewerId()));
            existingData.setSecondaryInterviewer(secondaryInterviewer);
        } else {
            existingData.setSecondaryInterviewer(null);
        }

        if (updatedData.getPanelMembersIds() != null) {
            List<Employee> panelMembers = employeeRepository.findAllById(updatedData.getPanelMembersIds());
            if (panelMembers.size() != updatedData.getPanelMembersIds().size()) {
                throw new RuntimeException("One or more panel members not found");
            }
            existingData.setPanelMembers(panelMembers);
        } else {
            existingData.setPanelMembers(new ArrayList<>());
        }

        InterviewPanel savedData = interviewPanelRepository.save(existingData);
        return todto(savedData);
    }

    private String safeFullName(Employee emp) {
        if (emp == null) return null;
        String first = emp.getFirstName() == null ? "" : emp.getFirstName().trim();
        String last = emp.getLastName() == null ? "" : emp.getLastName().trim();
        String full = (first + " " + last).trim();
        return full.isEmpty() ? null : full;
    }

    private InterviewPanelResponse todto(InterviewPanel interviewPanel) {
        InterviewPanelResponse res = new InterviewPanelResponse();

        res.setId(interviewPanel.getId());
        res.setPanelCode(interviewPanel.getPanelCode());
        res.setPanelName(interviewPanel.getPanelName());
        res.setStatus(interviewPanel.getStatus());
        res.setLastChangeAt(interviewPanel.getCreatedAt());
        res.setLastChangeBy(interviewPanel.getCreatedBy());

        // Department
        if (interviewPanel.getDepartment() != null) {
            res.setDepartmentId(interviewPanel.getDepartment().getId());
            res.setDepartmentName(interviewPanel.getDepartment().getName());
        }

        // Primary Interviewer
        if (interviewPanel.getPrimaryInterviewer() != null) {
            res.setPrimaryInterviewerId(interviewPanel.getPrimaryInterviewer().getId());
            res.setPrimaryInterviewerName(safeFullName(interviewPanel.getPrimaryInterviewer()));
        }

        // Secondary Interviewer
        if (interviewPanel.getSecondaryInterviewer() != null) {
            res.setSecondaryInterviewerId(interviewPanel.getSecondaryInterviewer().getId());
            res.setSecondaryInterviewerName(safeFullName(interviewPanel.getSecondaryInterviewer()));
        }

        // Panel Members
        List<Employee> members = interviewPanel.getPanelMembers();
        if (members != null && !members.isEmpty()) {
            res.setPanelMembersIds(
                    members.stream()
                            .map(Employee::getId)
                            .toList()
            );
            res.setPanelMembersNames(
                    members.stream()
                            .map(this::safeFullName)
                            .filter(name -> name != null)
                            .toList()
            );
        } else {
            res.setPanelMembersIds(Collections.emptyList());
            res.setPanelMembersNames(Collections.emptyList());
        }

        return res;
    }

    public InterviewPanel toentity(InterviewPanelResponse dto) {
        InterviewPanel res = new InterviewPanel();
        res.setId(dto.getId());
        res.setPanelCode(dto.getPanelCode());
        res.setPanelName(dto.getPanelName());
        res.setStatus(dto.getStatus());

        Department department = new Department();
        department.setId(dto.getDepartmentId());
        res.setDepartment(department);

        Employee primaryInterviewer = new Employee();
        primaryInterviewer.setId(dto.getPrimaryInterviewerId());
        res.setPrimaryInterviewer(primaryInterviewer);

        if (dto.getSecondaryInterviewerId() != null) {
            Employee secondaryInterviewer = new Employee();
            secondaryInterviewer.setId(dto.getSecondaryInterviewerId());
            res.setSecondaryInterviewer(secondaryInterviewer);
        }

        if (dto.getPanelMembersIds() != null) {
            List<Employee> panelMembers = dto.getPanelMembersIds().stream().map(id -> {
                Employee employee = new Employee();
                employee.setId(id);
                return employee;
            }).toList();
            res.setPanelMembers(panelMembers);
        }

        return res;
    }
}