package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.task.domain.RoleType;
import com.hrms.task.dto.AssigneeOptionResponse;
import com.hrms.task.dto.DepartmentAssigneesResponse;
import com.hrms.task.infrastructure.TaskRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Feeds the "Assign To" dropdown / assignment panel, grouped department-wise.
 *   ADMIN (top-level)         -> ONLY active managers
 *   ADMIN (parentTaskId != null) -> parent task's manager + that manager's active direct-report employees
 *   MANAGER                   -> ONLY direct-report active employees
 *   HR / EMPLOYEE             -> 403 Forbidden (HR is strictly read-only for task management)
 */
@Service
public class GetAssignableEmployeesUseCase {

    private final AccessScopeService scope;
    private final EmployeeRepository employeeRepo;
    private final TaskRepository taskRepo;

    public GetAssignableEmployeesUseCase(AccessScopeService scope, EmployeeRepository employeeRepo) {
        this(scope, employeeRepo, null);
    }

    @Autowired
    public GetAssignableEmployeesUseCase(
            AccessScopeService scope,
            EmployeeRepository employeeRepo,
            TaskRepository taskRepo) {
        this.scope = scope;
        this.employeeRepo = employeeRepo;
        this.taskRepo = taskRepo;
    }

    public List<DepartmentAssigneesResponse> execute(String email, Long departmentId) {
        return execute(email, departmentId, null);
    }

    public List<DepartmentAssigneesResponse> execute(String email, Long departmentId, Long parentTaskId) {
        Employee me = scope.currentUser(email);
        scope.assertCanWriteTasks(me);

        com.hrms.task.domain.Task parentTask = (parentTaskId != null && taskRepo != null)
                ? taskRepo.findById(parentTaskId).orElse(null)
                : null;
        Set<Long> parentMgrIds = parentTask != null
                ? scope.resolveResponsibleManagerIds(parentTask)
                : Set.of();

        List<Employee> candidates = switch (scope.roleOf(me)) {
            case ADMIN -> employeeRepo.findByIsActiveTrueAndIsDeletedFalse().stream()
                    .filter(e -> !Boolean.TRUE.equals(e.getIsRetirement()))
                    .filter(e -> {
                        RoleType rt = scope.roleOf(e);
                        if (parentTask == null) {
                            return rt == RoleType.MANAGER
                                    || (scope.isAllowAdminDirectEmployeeAssignment() && rt == RoleType.EMPLOYEE);
                        }
                        if (rt == RoleType.MANAGER) {
                            return parentMgrIds.isEmpty() || (e.getId() != null && parentMgrIds.contains(e.getId()));
                        }
                        if (rt == RoleType.EMPLOYEE) {
                            return !parentMgrIds.isEmpty()
                                    && e.getManager() != null
                                    && e.getManager().getId() != null
                                    && parentMgrIds.contains(e.getManager().getId());
                        }
                        return false;
                    })
                    .toList();
            case MANAGER -> scope.directReports(me).stream()
                    .filter(e -> scope.roleOf(e) == RoleType.EMPLOYEE)
                    .toList();
            case HR, EMPLOYEE -> throw scope.forbidden("You are not authorized to assign tasks");
        };

        List<Employee> filtered = candidates.stream()
                .filter(e -> !scope.isSame(e, me))
                .filter(e -> departmentId == null
                        || (e.getDepartment() != null && departmentId.equals(e.getDepartment().getId())))
                .toList();

        Map<Long, Long> workloadMap = new HashMap<>();
        if (taskRepo != null && !filtered.isEmpty()) {
            List<Long> ids = filtered.stream().map(Employee::getId).filter(Objects::nonNull).toList();
            if (!ids.isEmpty()) {
                for (Object[] row : taskRepo.countActiveWorkloadByEmployeeIds(ids)) {
                    Long empId = ((Number) row[0]).longValue();
                    long count = row[1] != null ? ((Number) row[1]).longValue() : 0L;
                    workloadMap.put(empId, count);
                }
            }
        }

        Map<Long, List<Employee>> byDept = filtered.stream()
                .collect(Collectors.groupingBy(
                        e -> e.getDepartment() != null ? e.getDepartment().getId() : -1L,
                        LinkedHashMap::new, Collectors.toList()));

        return byDept.entrySet().stream().map(en -> {
            List<Employee> list = en.getValue();
            Employee first = list.get(0);

            DepartmentAssigneesResponse d = new DepartmentAssigneesResponse();
            d.setDepartmentId(en.getKey() == -1L ? null : en.getKey());
            d.setDepartmentName(first.getDepartment() != null ? first.getDepartment().getName() : "No Department");
            d.setEmployees(list.stream().map(e -> option(e, workloadMap))
                    .sorted(Comparator.comparing(AssigneeOptionResponse::getName, String.CASE_INSENSITIVE_ORDER))
                    .toList());
            return d;
        }).sorted(Comparator.comparing(DepartmentAssigneesResponse::getDepartmentName,
                String.CASE_INSENSITIVE_ORDER)).toList();
    }

    private AssigneeOptionResponse option(Employee e, Map<Long, Long> workloadMap) {
        AssigneeOptionResponse o = new AssigneeOptionResponse();
        o.setId(e.getId());
        o.setEmployeeCode(e.getEmployeeCode());
        o.setName(e.getFullName());
        o.setEmail(e.getEmail());
        o.setRole(scope.roleOf(e).name());
        o.setActiveTaskCount(workloadMap.getOrDefault(e.getId(), 0L));
        if (e.getDepartment() != null) {
            o.setDepartmentId(e.getDepartment().getId());
            o.setDepartment(e.getDepartment().getName());
        }
        if (e.getBranch() != null) {
            o.setBranchId(e.getBranch().getId());
            o.setBranchName(e.getBranch().getName());
        }
        return o;
    }
}
