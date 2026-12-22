package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.task.domain.RoleType;
import com.hrms.task.domain.Task;
import com.hrms.task.infrastructure.TaskAssignmentRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;

/**
 * Single source of truth for role & object-level access rules in Task Management.
 * - ADMIN:    org-wide read/write; assigns to MANAGERS (or EMPLOYEES if configured)
 * - HR:       STRICTLY READ-ONLY across authorized org-wide scope (no create/assign/edit/delete/review)
 * - MANAGER:  manages own & direct-report tasks; assigns only to active direct-report EMPLOYEES
 * - EMPLOYEE: views own assigned tasks/subtasks; accepts, logs daily work, submits final work, comments
 */
@Service
public class AccessScopeService {

    private final EmployeeRepository employeeRepo;
    private final TaskAssignmentRepository assignmentRepo;
    private final boolean allowAdminDirectEmployeeAssignment;

    @Autowired
    public AccessScopeService(
            EmployeeRepository employeeRepo,
            TaskAssignmentRepository assignmentRepo,
            @Value("${hrms.task.allow-admin-direct-employee-assignment:false}") boolean allowAdminDirectEmployeeAssignment) {
        this.employeeRepo = employeeRepo;
        this.assignmentRepo = assignmentRepo;
        this.allowAdminDirectEmployeeAssignment = allowAdminDirectEmployeeAssignment;
    }

    public AccessScopeService(EmployeeRepository employeeRepo) {
        this(employeeRepo, null, false);
    }

    public boolean isAllowAdminDirectEmployeeAssignment() {
        return allowAdminDirectEmployeeAssignment;
    }

    public Employee currentUser(String email) {
        if (email == null || email.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        Employee emp = employeeRepo.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not found: " + email));
        if (Boolean.TRUE.equals(emp.getIsDeleted()) || Boolean.FALSE.equals(emp.getIsActive())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User account is inactive or deleted");
        }
        return emp;
    }

    public RoleType roleOf(Employee e) {
        return RoleType.from(e != null && e.getRole() != null ? e.getRole().getName() : null);
    }

    /** Organization-wide READ scope (Admin and HR). */
    public boolean isPrivileged(Employee e) {
        return roleOf(e).isPrivileged();
    }

    public boolean isAdmin(Employee e) {
        return roleOf(e) == RoleType.ADMIN;
    }

    public boolean isHr(Employee e) {
        return roleOf(e) == RoleType.HR;
    }

    public void assertCanWriteTasks(Employee actor) {
        RoleType role = roleOf(actor);
        if (role == RoleType.HR) {
            throw forbidden("HR role is strictly read-only for task management");
        }
        if (role == RoleType.EMPLOYEE) {
            throw forbidden("Employees cannot perform this task management action");
        }
    }

    public void assertNotHrReadOnly(Employee actor) {
        if (roleOf(actor) == RoleType.HR) {
            throw forbidden("HR role is strictly read-only for task management");
        }
    }

    public boolean isSame(Employee a, Employee b) {
        return a != null && b != null && a.getId() != null && a.getId().equals(b.getId());
    }

    public boolean isManagerOf(Employee manager, Employee emp) {
        return emp != null && emp.getManager() != null && isSame(emp.getManager(), manager);
    }

    public List<Employee> directReports(Employee manager) {
        return employeeRepo.findByManager_Id(manager.getId()).stream()
                .filter(e -> !Boolean.TRUE.equals(e.getIsDeleted())
                        && !Boolean.FALSE.equals(e.getIsActive())
                        && !Boolean.TRUE.equals(e.getIsRetirement()))
                .toList();
    }

    /** Employees whose progress / data the viewer may see. */
    public List<Employee> visibleEmployees(Employee viewer) {
        return switch (roleOf(viewer)) {
            case ADMIN, HR -> employeeRepo.findByIsActiveTrueAndIsDeletedFalse().stream()
                    .filter(e -> roleOf(e) == RoleType.MANAGER || roleOf(e) == RoleType.EMPLOYEE)
                    .toList();
            case MANAGER -> directReports(viewer);
            case EMPLOYEE -> List.of(viewer);
        };
    }

    /**
     * Resolves the responsible manager IDs for a parent task (walking up ancestors if needed).
     * Used when Admin assigns a subtask to the parent task's manager or that manager's direct employees.
     */
    public java.util.Set<Long> resolveResponsibleManagerIds(Task parentTask) {
        java.util.Set<Long> managerIds = new java.util.LinkedHashSet<>();
        if (parentTask == null) return managerIds;

        java.util.Set<Long> visited = new java.util.HashSet<>();
        Task cursor = parentTask;
        int depth = 0;
        while (cursor != null && depth < 12) {
            if (cursor.getId() != null && !visited.add(cursor.getId())) break;

            collectManagerIdsFromEmployee(cursor.getAssignedTo(), managerIds);
            if (assignmentRepo != null && cursor.getId() != null) {
                for (com.hrms.task.domain.TaskAssignment ta :
                        assignmentRepo.findByTask_IdAndIsActiveTrueOrderByIsPrimaryDescAssignedAtAsc(cursor.getId())) {
                    collectManagerIdsFromEmployee(ta.getAssignee(), managerIds);
                }
            }
            if (!managerIds.isEmpty()) {
                return managerIds;
            }
            cursor = cursor.getParentTask();
            depth++;
        }
        return managerIds;
    }

    private void collectManagerIdsFromEmployee(Employee emp, java.util.Set<Long> managerIds) {
        if (emp == null || emp.getId() == null) return;
        RoleType rt = roleOf(emp);
        if (rt == RoleType.MANAGER) {
            managerIds.add(emp.getId());
        } else if (rt == RoleType.EMPLOYEE && emp.getManager() != null && emp.getManager().getId() != null) {
            managerIds.add(emp.getManager().getId());
        }
    }

    public void assertCanAssign(Employee assigner, Employee assignee) {
        assertCanAssign(assigner, assignee, null);
    }

    public void assertCanAssign(Employee assigner, Employee assignee, Task parentTask) {
        switch (roleOf(assigner)) {
            case ADMIN -> {
                RoleType targetRole = roleOf(assignee);
                if (parentTask == null) {
                    if (targetRole == RoleType.MANAGER) return;
                    if (allowAdminDirectEmployeeAssignment && targetRole == RoleType.EMPLOYEE) return;
                    throw forbidden("Admin can assign top-level tasks only to managers");
                }
                // Subtask assignment by Admin: allowed for the parent task's manager OR that manager's direct employees
                java.util.Set<Long> parentMgrIds = resolveResponsibleManagerIds(parentTask);
                if (targetRole == RoleType.MANAGER) {
                    if (parentMgrIds.isEmpty() || parentMgrIds.contains(assignee.getId())) return;
                    throw forbidden("Admin can assign subtasks only to the parent task's manager or that manager's employees");
                }
                if (targetRole == RoleType.EMPLOYEE) {
                    if (!parentMgrIds.isEmpty()
                            && assignee.getManager() != null
                            && assignee.getManager().getId() != null
                            && parentMgrIds.contains(assignee.getManager().getId())) {
                        return;
                    }
                    throw forbidden("Admin can assign subtasks only to employees belonging to the parent task's manager");
                }
                throw forbidden("Admin can assign subtasks only to the parent task's manager or corresponding employees");
            }
            case HR -> throw forbidden("HR role is strictly read-only and cannot assign tasks");
            case MANAGER -> {
                if (roleOf(assignee) != RoleType.EMPLOYEE || !isManagerOf(assigner, assignee))
                    throw forbidden("Managers can assign tasks only to their own direct-report employees");
            }
            case EMPLOYEE -> throw forbidden("Employees cannot assign tasks");
        }
    }

    public void assertCanViewEmployee(Employee viewer, Employee target) {
        if (isPrivileged(viewer) || isSame(viewer, target) || isManagerOf(viewer, target)) return;
        throw forbidden("You are not allowed to view this employee");
    }

    public boolean isAssignedToTask(Employee user, Task t) {
        if (user == null || t == null) return false;
        if (isSame(user, t.getAssignedTo())) return true;
        if (assignmentRepo != null && t.getId() != null && user.getId() != null) {
            return assignmentRepo.findFirstByTask_IdAndAssignee_IdAndIsActiveTrueOrderByIsPrimaryDescIdAsc(t.getId(), user.getId()).isPresent();
        }
        return false;
    }

    public boolean canViewTask(Employee viewer, Task t) {
        if (t == null || viewer == null) return false;
        if (isPrivileged(viewer) || isAssignedToTask(viewer, t)) {
            return true;
        }
        RoleType role = roleOf(viewer);
        if (role == RoleType.MANAGER) {
            if (isSame(viewer, t.getAssignedBy()) || isManagerOf(viewer, t.getAssignedTo())) {
                return true;
            }
            if (assignmentRepo != null && t.getId() != null) {
                return assignmentRepo.findByTask_IdAndIsActiveTrueOrderByIsPrimaryDescAssignedAtAsc(t.getId())
                        .stream()
                        .anyMatch(a -> isManagerOf(viewer, a.getAssignee()));
            }
        }
        return false;
    }

    public void assertCanViewTask(Employee viewer, Task t) {
        if (!canViewTask(viewer, t)) throw forbidden("You are not allowed to view this task");
    }

    /** Who may edit, delete, reassign, or approve/return work. HR and EMPLOYEE are always false. */
    public boolean canReviewTask(Employee viewer, Task t) {
        if (viewer == null || t == null) return false;
        RoleType role = roleOf(viewer);
        if (role == RoleType.HR || role == RoleType.EMPLOYEE) {
            return false;
        }
        if (role == RoleType.ADMIN) {
            return true;
        }
        // Prevent a manager from reviewing/approving their own self-assigned task
        if (isAssignedToTask(viewer, t) && !isManagerOf(viewer, t.getAssignedTo())) {
            return false;
        }
        // Manager can review if they created/assigned it or manage the assignee
        if (isSame(viewer, t.getAssignedBy()) || isManagerOf(viewer, t.getAssignedTo())) {
            return true;
        }
        if (assignmentRepo != null && t.getId() != null) {
            return assignmentRepo.findByTask_IdAndIsActiveTrueOrderByIsPrimaryDescAssignedAtAsc(t.getId())
                    .stream()
                    .anyMatch(a -> isManagerOf(viewer, a.getAssignee()));
        }
        return false;
    }

    /** Who may create subtasks under a task or delegate/reassign a task assigned to them down to their team. */
    public boolean canDelegateOrCreateSubtask(Employee actor, Task task) {
        if (actor == null || task == null) return false;
        RoleType role = roleOf(actor);
        if (role == RoleType.HR || role == RoleType.EMPLOYEE) {
            return false;
        }
        if (role == RoleType.ADMIN) {
            return true;
        }
        return canReviewTask(actor, task) || isAssignedToTask(actor, task);
    }

    public Employee resolveAssignableEmployee(Long assigneeId, Employee actor) {
        return resolveAssignableEmployee(assigneeId, actor, null);
    }

    public Employee resolveAssignableEmployee(Long assigneeId, Employee actor, Task parentTask) {
        assertCanWriteTasks(actor);
        Employee assignee = employeeRepo.findById(assigneeId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Employee not found with ID: " + assigneeId));
        if (Boolean.TRUE.equals(assignee.getIsDeleted())
                || Boolean.FALSE.equals(assignee.getIsActive())
                || Boolean.TRUE.equals(assignee.getIsRetirement())) {
            throw badRequest("Selected employee is inactive, retired, or deleted: " + assignee.getFullName());
        }
        assertCanAssign(actor, assignee, parentTask);
        return assignee;
    }

    public void validateJoiningDate(Employee assignee, java.time.LocalDateTime startDate, java.time.LocalDateTime dueDate) {
        if (assignee == null || assignee.getJoiningDate() == null) return;
        LocalDate joinDate = assignee.getJoiningDate();
        if (dueDate != null && dueDate.toLocalDate().isBefore(joinDate)) {
            throw badRequest("Task due date cannot be earlier than " + assignee.getFullName() + "'s joining date (" + joinDate + ")");
        }
        if (startDate != null && startDate.toLocalDate().isBefore(joinDate)) {
            throw badRequest("Task start date cannot be earlier than " + assignee.getFullName() + "'s joining date (" + joinDate + ")");
        }
    }

    public ResponseStatusException forbidden(String msg) {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, msg);
    }

    public ResponseStatusException badRequest(String msg) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, msg);
    }

    public ResponseStatusException conflict(String msg) {
        return new ResponseStatusException(HttpStatus.CONFLICT, msg);
    }
}
