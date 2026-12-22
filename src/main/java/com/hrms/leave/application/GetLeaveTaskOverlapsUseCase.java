package com.hrms.leave.application;

import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.dto.LeaveTaskOverlapResponse;
import com.hrms.leave.infrastructure.LeaveRepository;
import com.hrms.task.domain.Task;
import com.hrms.task.domain.TaskStatus;
import com.hrms.task.infrastructure.TaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class GetLeaveTaskOverlapsUseCase {

    private final EmployeeRepository employeeRepo;
    private final LeaveRepository leaveRepo;
    private final TaskRepository taskRepo;
    private final LeaveScopeHelper scopeHelper;

    @Transactional(readOnly = true)
    public List<LeaveTaskOverlapResponse> execute(Principal principal) {
        Employee viewer = resolveViewer(principal);
        boolean isAdmin = scopeHelper.isAdmin(viewer);
        boolean isHr = scopeHelper.isHr(viewer);

        List<Leave> scopedApprovedLeaves = leaveRepo.findByStatusAndIsDeletedFalse(LeaveStatus.APPROVED).stream()
                .filter(l -> l.getEmployee() != null && l.getStartDate() != null && l.getEndDate() != null)
                .filter(l -> {
                    Employee emp = l.getEmployee();
                    if (isAdmin) return true;
                    if (isHr) return scopeHelper.isEmployeeInHrScope(viewer, emp);
                    return scopeHelper.isDirectManager(viewer, emp);
                })
                .toList();

        if (scopedApprovedLeaves.isEmpty()) {
            return List.of();
        }

        Map<Long, List<Leave>> leavesByEmp = scopedApprovedLeaves.stream()
                .collect(Collectors.groupingBy(l -> l.getEmployee().getId()));

        Set<TaskStatus> activeStatuses = TaskStatus.getActiveStatuses();
        List<LeaveTaskOverlapResponse> overlaps = new ArrayList<>();

        for (Task task : taskRepo.findByIsDeletedFalse()) {
            if (task == null || Boolean.TRUE.equals(task.getIsDeleted()) || task.getAssignedTo() == null) {
                continue;
            }
            if (task.getStatus() == null || !activeStatuses.contains(task.getStatus())) {
                continue;
            }
            List<Leave> empLeaves = leavesByEmp.get(task.getAssignedTo().getId());
            if (empLeaves == null || empLeaves.isEmpty()) {
                continue;
            }

            java.time.LocalDateTime effectiveDue = task.getEffectiveDueDate() != null
                    ? task.getEffectiveDueDate()
                    : task.getDueDate();
            LocalDate taskStart = task.getStartDate() != null
                    ? task.getStartDate().toLocalDate()
                    : (effectiveDue != null ? effectiveDue.toLocalDate() : null);
            LocalDate taskDue = effectiveDue != null
                    ? effectiveDue.toLocalDate()
                    : taskStart;

            if (taskStart == null || taskDue == null) {
                continue;
            }

            for (Leave leave : empLeaves) {
                if (!taskStart.isAfter(leave.getEndDate()) && !taskDue.isBefore(leave.getStartDate())) {
                    Employee emp = leave.getEmployee();
                    overlaps.add(LeaveTaskOverlapResponse.builder()
                            .taskId(task.getId())
                            .taskTitle(task.getTitle())
                            .taskStatus(task.getStatus().name())
                            .taskStartDate(taskStart)
                            .taskDueDate(taskDue)
                            .employeeId(emp.getId())
                            .employeeName(emp.getFullName())
                            .employeeCode(emp.getEmployeeCode())
                            .leaveId(leave.getId())
                            .leaveType(leave.getLeaveType() != null ? leave.getLeaveType().getName() : null)
                            .leaveStartDate(leave.getStartDate())
                            .leaveEndDate(leave.getEndDate())
                            .isHalfDay(leave.getIsHalfDay())
                            .halfDaySession(leave.getHalfDaySession())
                            .build());
                }
            }
        }

        overlaps.sort(Comparator
                .comparing(LeaveTaskOverlapResponse::getLeaveStartDate, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(LeaveTaskOverlapResponse::getTaskId, Comparator.nullsLast(Comparator.naturalOrder())));
        return overlaps;
    }

    private Employee resolveViewer(Principal principal) {
        if (principal == null || principal.getName() == null || principal.getName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        return employeeRepo.findByEmail(principal.getName())
                .filter(e -> !Boolean.TRUE.equals(e.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Employee not found"));
    }
}
