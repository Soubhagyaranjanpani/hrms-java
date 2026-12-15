package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeSkillRepository;
import com.hrms.task.infrastructure.TaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;

@Service
@RequiredArgsConstructor
public class SmartAssignUseCase {

    private final EmployeeSkillRepository skillRepo;
    private final TaskRepository taskRepo;
    private final TaskLeaveOverlapValidator leaveOverlapValidator;

    public Long assign(String requiredSkill) {
        LocalDateTime today = LocalDate.now().atStartOfDay();
        return assign(requiredSkill, today, today);
    }

    public Long assign(String requiredSkill, LocalDateTime startDate, LocalDateTime dueDate) {
        return skillRepo.findBySkill_Name(requiredSkill)
                .stream()
                .map(s -> s.getEmployee())
                .filter(emp -> emp != null
                        && Boolean.TRUE.equals(emp.getIsActive())
                        && !Boolean.TRUE.equals(emp.getIsDeleted()))
                .filter(emp -> leaveOverlapValidator == null
                        || !leaveOverlapValidator.inspectOverlap(emp, startDate, dueDate).hasOverlap())
                .min(Comparator.comparing(emp ->
                        taskRepo.findByAssignedToAndIsDeletedFalse(emp).size()
                ))
                .map(Employee::getId)
                .orElseThrow(() -> new RuntimeException("No suitable employee found for skill: " + requiredSkill));
    }
}