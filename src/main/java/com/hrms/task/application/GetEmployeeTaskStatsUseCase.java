package com.hrms.task.application;



import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.task.domain.TaskStatus;
import com.hrms.task.dto.EmployeeTaskStatsResponse;
import com.hrms.task.infrastructure.TaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class GetEmployeeTaskStatsUseCase {

    private final TaskRepository taskRepo;
    private final EmployeeRepository employeeRepo;
    private final AccessScopeService accessScope;

    @Transactional(readOnly = true)
    public EmployeeTaskStatsResponse execute(Long employeeId) {
        return execute(employeeId, null);
    }

    @Transactional(readOnly = true)
    public EmployeeTaskStatsResponse execute(Long employeeId, String viewerEmail) {
        Employee emp = employeeRepo.findById(employeeId)
                .filter(e -> !Boolean.TRUE.equals(e.getIsDeleted()))
                .orElseThrow(() -> accessScope.badRequest("Employee not found"));

        if (viewerEmail != null) {
            Employee viewer = accessScope.currentUser(viewerEmail);
            accessScope.assertCanViewEmployee(viewer, emp);
        }

        EmployeeTaskStatsResponse res = new EmployeeTaskStatsResponse();

        res.setEmployeeId(emp.getId());
        res.setEmployeeName(emp.getFirstName() + " " + emp.getLastName());

        // 🔥 Total Assigned
        Long total = taskRepo.countByAssignedToIdAndIsDeletedFalse(employeeId);
        res.setTotalAssigned(total != null ? total : 0);

        // 🔥 Status wise
        res.setPendingApproval(
                safeCount(taskRepo.countByAssignedToIdAndStatusAndIsDeletedFalse(
                        employeeId, TaskStatus.PENDING_APPROVAL))
        );

        res.setInProgress(
                safeCount(taskRepo.countByAssignedToIdAndStatusAndIsDeletedFalse(
                        employeeId, TaskStatus.IN_PROGRESS))
        );

        res.setCompleted(
                safeCount(taskRepo.countByAssignedToIdAndStatusAndIsDeletedFalse(
                        employeeId, TaskStatus.COMPLETED))
        );

        // Overdue (dueDate passed, excluding terminal states COMPLETED, REJECTED, CANCELLED, and DRAFT)
        Long overdue = taskRepo.countByAssignedToIdAndDueDateBeforeAndStatusNotInAndIsDeletedFalse(
                employeeId,
                LocalDateTime.now(),
                java.util.List.of(TaskStatus.COMPLETED, TaskStatus.REJECTED, TaskStatus.CANCELLED, TaskStatus.DRAFT)
        );

        res.setOverdue(overdue != null ? overdue : 0);

        return res;
    }

    private Long safeCount(Long value) {
        return value != null ? value : 0;
    }
}