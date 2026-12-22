package com.hrms.task.domain;

import java.util.Locale;

public enum RoleType {
    ADMIN, HR, MANAGER, EMPLOYEE;

    /** Accepts "ADMIN", "ROLE_ADMIN", "Super Admin", "Administrator", etc. Unknown values become EMPLOYEE. */
    public static RoleType from(Object raw) {
        if (raw == null) return EMPLOYEE;
        String s = String.valueOf(raw).trim().toUpperCase(Locale.ROOT);
        if (s.startsWith("ROLE_")) {
            s = s.substring(5);
        }
        String normalized = s.replaceAll("[\\s_-]+", "");
        return switch (normalized) {
            case "ADMIN", "ADMINISTRATOR", "SUPERADMIN" -> ADMIN;
            case "HR", "HUMANRESOURCE", "HUMANRESOURCES", "HROFFICER", "HRMANAGER" -> HR;
            case "MANAGER", "TEAMLEAD", "TEAMLEADER", "REPORTINGMANAGER",
                 "PROJECTMANAGER", "DEPARTMENTMANAGER", "LINEMANAGER", "SUPERVISOR" -> MANAGER;
            default -> EMPLOYEE;
        };
    }

    /** Organization-wide read scope (Admin and HR). */
    public boolean isPrivileged() {
        return this == ADMIN || this == HR;
    }

    /** Strictly read-only oversight role for task management. */
    public boolean isReadOnly() {
        return this == HR;
    }

    /** Roles permitted to create/assign/edit/review/delete tasks. */
    public boolean canManageTasks() {
        return this == ADMIN || this == MANAGER;
    }
}
