package com.hrms.leave.engine;

import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.application.LeaveScopeHelper;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.LeaveApprovalConfig;
import com.hrms.leave.domain.enums.ApprovalRoleType;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
@RequiredArgsConstructor
public class ApproverResolverImpl implements ApproverResolver {

    private final EmployeeRepository employeeRepository;
    private final LeaveScopeHelper scopeHelper;

    @Override
    public Employee resolveNextApprover(Leave leave, LeaveApprovalConfig config) {
        if (leave == null || leave.getEmployee() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Leave applicant is missing");
        }
        if (config == null || config.getRoleType() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Approval configuration is incomplete");
        }

        Employee applicant = leave.getEmployee();

        if (config.getRoleType() == ApprovalRoleType.MANAGER) {
            Employee manager = applicant.getManager();
            if (manager == null || Boolean.TRUE.equals(manager.getIsDeleted()) || Boolean.FALSE.equals(manager.getIsActive())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "No active reporting manager is assigned to " + applicant.getFullName());
            }
            if (scopeHelper.isSameEmployee(manager, applicant)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Reporting manager cannot be the applicant themselves");
            }
            if (scopeHelper.isAdmin(manager)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Admin cannot be selected as a leave reviewer; assign an eligible non-Admin reporting manager");
            }
            return manager;
        }

        if (config.getRoleType() == ApprovalRoleType.HR) {
            return resolveUnambiguousHrReviewer(applicant);
        }

        if (config.getRoleType() == ApprovalRoleType.ADMIN) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Admin cannot be selected as a reviewer for the leave approval workflow");
        }

        throw new ResponseStatusException(HttpStatus.CONFLICT, "Unsupported approval role: " + config.getRoleType());
    }

    private Employee resolveUnambiguousHrReviewer(Employee applicant) {
        List<Employee> activeHrs = employeeRepository.findByIsActiveTrueAndIsDeletedFalse().stream()
                .filter(scopeHelper::isHr)
                .filter(hr -> !scopeHelper.isSameEmployee(hr, applicant))
                .toList();

        if (activeHrs.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "No active HR reviewer is configured in the system");
        }

        Long empBranchId = scopeHelper.resolveBranchId(applicant);
        Long empDeptId = scopeHelper.resolveDepartmentId(applicant);

        if (empBranchId != null) {
            List<Employee> branchHrs = activeHrs.stream()
                    .filter(hr -> empBranchId.equals(scopeHelper.resolveBranchId(hr)))
                    .toList();
            if (branchHrs.size() == 1) {
                return branchHrs.get(0);
            }
            if (branchHrs.size() > 1) {
                if (empDeptId != null) {
                    List<Employee> branchDeptHrs = branchHrs.stream()
                            .filter(hr -> empDeptId.equals(scopeHelper.resolveDepartmentId(hr)))
                            .toList();
                    if (branchDeptHrs.size() == 1) {
                        return branchDeptHrs.get(0);
                    }
                    if (branchDeptHrs.size() > 1) {
                        throw new ResponseStatusException(HttpStatus.CONFLICT,
                                "HR routing is ambiguous: multiple HR reviewers belong to the employee's branch and department");
                    }
                }
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "HR routing is ambiguous: multiple HR reviewers belong to the employee's branch");
            }
        }

        if (empDeptId != null) {
            List<Employee> deptHrs = activeHrs.stream()
                    .filter(hr -> empDeptId.equals(scopeHelper.resolveDepartmentId(hr)))
                    .toList();
            if (deptHrs.size() == 1) {
                return deptHrs.get(0);
            }
            if (deptHrs.size() > 1) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "HR routing is ambiguous: multiple HR reviewers belong to the employee's department");
            }
        }

        List<Employee> unscopedHrs = activeHrs.stream()
                .filter(hr -> scopeHelper.resolveBranchId(hr) == null && scopeHelper.resolveDepartmentId(hr) == null)
                .toList();
        if (unscopedHrs.size() == 1) {
            return unscopedHrs.get(0);
        }
        if (unscopedHrs.size() > 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "HR routing is ambiguous: multiple corporate HR reviewers exist without branch assignment");
        }

        throw new ResponseStatusException(HttpStatus.CONFLICT,
                "No HR reviewer matches this employee's branch or department");
    }
}
