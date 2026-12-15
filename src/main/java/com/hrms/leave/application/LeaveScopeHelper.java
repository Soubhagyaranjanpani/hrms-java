package com.hrms.leave.application;

import com.hrms.employee.domain.Employee;
import com.hrms.leave.domain.Leave;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/**
 * Role, organizational, and visibility scoping rules for the Leave module.
 */
@Component
public class LeaveScopeHelper {

    public String normalizeRole(Employee emp) {
        if (emp == null || emp.getRole() == null || emp.getRole().getName() == null) {
            return emp == null ? "" : "EMPLOYEE";
        }
        String raw = emp.getRole().getName().trim();
        if (raw.toUpperCase(Locale.ROOT).startsWith("ROLE_")) {
            raw = raw.substring(5);
        }
        String normalized = raw.toUpperCase(Locale.ROOT).replaceAll("[\\s_-]+", "");
        if ("ADMIN".equals(normalized) || "ADMINISTRATOR".equals(normalized) || "SUPERADMIN".equals(normalized)) {
            return "ADMIN";
        }
        if ("HR".equals(normalized)
                || "HUMANRESOURCE".equals(normalized)
                || "HUMANRESOURCES".equals(normalized)
                || "HROFFICER".equals(normalized)
                || "HRMANAGER".equals(normalized)) {
            return "HR";
        }
        if ("MANAGER".equals(normalized)
                || "TEAMLEAD".equals(normalized)
                || "TEAMLEADER".equals(normalized)
                || "REPORTINGMANAGER".equals(normalized)
                || "PROJECTMANAGER".equals(normalized)
                || "DEPARTMENTMANAGER".equals(normalized)
                || "LINEMANAGER".equals(normalized)
                || "SUPERVISOR".equals(normalized)) {
            return "MANAGER";
        }
        return "EMPLOYEE";
    }

    public boolean isAdmin(Employee emp) {
        return "ADMIN".equals(normalizeRole(emp));
    }

    public boolean isHr(Employee emp) {
        return "HR".equals(normalizeRole(emp));
    }

    public boolean isManager(Employee emp) {
        return "MANAGER".equals(normalizeRole(emp));
    }

    public boolean isSameEmployee(Employee a, Employee b) {
        return a != null && b != null && a.getId() != null && a.getId().equals(b.getId());
    }

    public boolean isDirectManager(Employee manager, Employee target) {
        return manager != null
                && target != null
                && manager.getId() != null
                && target.getManager() != null
                && manager.getId().equals(target.getManager().getId());
    }

    public Long resolveBranchId(Employee emp) {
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

    public String resolveBranchName(Employee emp) {
        if (emp == null) {
            return null;
        }
        if (emp.getBranch() != null && emp.getBranch().getName() != null) {
            return emp.getBranch().getName();
        }
        if (emp.getDepartment() != null && emp.getDepartment().getBranch() != null) {
            return emp.getDepartment().getBranch().getName();
        }
        return null;
    }

    public Long resolveDepartmentId(Employee emp) {
        if (emp == null || emp.getDepartment() == null) {
            return null;
        }
        return emp.getDepartment().getId();
    }

    public String resolveDepartmentName(Employee emp) {
        if (emp == null || emp.getDepartment() == null) {
            return null;
        }
        return emp.getDepartment().getName();
    }

    public boolean isEmployeeInHrScope(Employee hr, Employee target) {
        if (hr == null || target == null || !isHr(hr)) {
            return false;
        }
        if (isSameEmployee(hr, target)) {
            return false;
        }
        if (isDirectManager(hr, target)) {
            return true;
        }
        if (isAdmin(target) || isHr(target)) {
            return false;
        }
        Long hrBranchId = resolveBranchId(hr);
        Long targetBranchId = resolveBranchId(target);
        Long hrDeptId = resolveDepartmentId(hr);
        Long targetDeptId = resolveDepartmentId(target);

        if (hrBranchId == null && hrDeptId == null) {
            return true;
        }
        if (hrBranchId != null && targetBranchId != null) {
            return hrBranchId.equals(targetBranchId);
        }
        if (hrDeptId != null && targetDeptId != null) {
            return hrDeptId.equals(targetDeptId);
        }
        return false;
    }

    public boolean canViewLeave(Employee viewer, Leave leave) {
        if (viewer == null || leave == null || leave.getEmployee() == null) {
            return false;
        }
        if (isAdmin(viewer)) {
            return true;
        }
        if (isSameEmployee(viewer, leave.getEmployee())) {
            return true;
        }
        if (leave.getCurrentApprover() != null && isSameEmployee(viewer, leave.getCurrentApprover())) {
            return true;
        }
        if (isDirectManager(viewer, leave.getEmployee())) {
            return true;
        }
        return isHr(viewer) && isEmployeeInHrScope(viewer, leave.getEmployee());
    }

    public ProratedCalculation calculateJoiningProrated(LocalDate joiningDate, double yearlyDays, int targetYear) {
        if (joiningDate == null || yearlyDays <= 0) {
            return new ProratedCalculation(0.0, 0.0);
        }
        int currentYear = LocalDate.now().getYear();
        LocalDate asOf = (targetYear != currentYear)
                ? LocalDate.of(targetYear, 12, 31)
                : LocalDate.now();

        if (asOf.isBefore(joiningDate)) {
            return new ProratedCalculation(0.0, 0.0);
        }

        int completedMonths = (asOf.getYear() - joiningDate.getYear()) * 12
                + (asOf.getMonthValue() - joiningDate.getMonthValue());
        while (completedMonths > 0 && joiningDate.plusMonths(completedMonths).isAfter(asOf)) {
            completedMonths--;
        }

        LocalDate anchor = joiningDate.plusMonths(completedMonths);
        LocalDate nextAnchor = joiningDate.plusMonths(completedMonths + 1);
        long cycleDays = Math.max(1L, ChronoUnit.DAYS.between(anchor, nextAnchor));
        long partialDays = Math.max(0L, ChronoUnit.DAYS.between(anchor, asOf));
        double fraction = Math.min(1.0, (double) partialDays / cycleDays);
        double effectiveMonths = Math.min(12.0, completedMonths + fraction);

        double roundedMonths = round2(effectiveMonths);
        double proratedDays = round2((yearlyDays * effectiveMonths) / 12.0);
        return new ProratedCalculation(roundedMonths, proratedDays);
    }

    public static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    public record ProratedCalculation(double effectiveMonths, double proratedDays) {}
}
