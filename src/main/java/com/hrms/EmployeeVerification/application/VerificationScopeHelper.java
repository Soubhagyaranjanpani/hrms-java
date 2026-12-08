package com.hrms.EmployeeVerification.application;

import com.hrms.employee.domain.Employee;

import java.util.Locale;

/**
 * Role and HR-employee scoping rules for client site verification requests.
 * - Individual Employee: sees only their own submissions.
 * - HR: sees and reviews only submissions from employees under that HR
 *   (direct manager link, same branch, or same department when branch is absent).
 * - Admin: sees all submissions across the organization, read-only (cannot approve/reject).
 */
public final class VerificationScopeHelper {

    private VerificationScopeHelper() {}

    public static String normalizeRole(Employee emp) {
        if (emp == null || emp.getRole() == null || emp.getRole().getName() == null) {
            return "";
        }
        String raw = emp.getRole().getName().trim();
        if (raw.toUpperCase(Locale.ROOT).startsWith("ROLE_")) {
            raw = raw.substring(5);
        }
        return raw.toUpperCase(Locale.ROOT).replaceAll("[\\s_-]+", "");
    }

    public static boolean isAdmin(Employee emp) {
        String r = normalizeRole(emp);
        return "ADMIN".equals(r) || "ADMINISTRATOR".equals(r) || "SUPERADMIN".equals(r);
    }

    public static boolean isHr(Employee emp) {
        String r = normalizeRole(emp);
        return "HR".equals(r)
                || "HUMANRESOURCE".equals(r)
                || "HUMANRESOURCES".equals(r)
                || "HROFFICER".equals(r)
                || "HRMANAGER".equals(r);
    }

    public static Long resolveBranchId(Employee emp) {
        if (emp == null) {
            return null;
        }
        if (emp.getBranch() != null && emp.getBranch().getId() != null) {
            return emp.getBranch().getId();
        }
        if (emp.getDepartment() != null && emp.getDepartment().getBranch() != null) {
            return emp.getDepartment().getBranch().getId();
        }
        return null;
    }

    public static boolean isEmployeeUnderHr(Employee hr, Employee target) {
        if (hr == null || target == null || !isHr(hr)) {
            return false;
        }
        if (hr.getId() != null && hr.getId().equals(target.getId())) {
            return false;
        }
        if (target.getManager() != null && hr.getId() != null
                && hr.getId().equals(target.getManager().getId())) {
            return true;
        }
        if (isAdmin(target) || isHr(target)) {
            return false;
        }
        Long hrBranchId = resolveBranchId(hr);
        Long targetBranchId = resolveBranchId(target);
        if (hrBranchId != null) {
            if (targetBranchId != null) {
                return hrBranchId.equals(targetBranchId);
            }
        }
        if (hr.getDepartment() != null && target.getDepartment() != null
                && hr.getDepartment().getId() != null && target.getDepartment().getId() != null) {
            return hr.getDepartment().getId().equals(target.getDepartment().getId());
        }
        return false;
    }
}
