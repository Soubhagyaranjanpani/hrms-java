package com.hrms.reimbursement.application;

import com.hrms.reimbursement.application.port.ReimbursementEmployee;

/**
 * The logged-in user as the reimbursement module sees them, built once per request by ReimbursementAccessGuard.
 *
 * admin / hr / finance come from the user's role. HR and Finance role names are configurable
 * (hrms.reimbursement.approval.hr-role, hrms.reimbursement.approval.finance-role).
 */
public record ReimbursementActor(ReimbursementEmployee employee, boolean admin, boolean hr, boolean finance) {

    public String employeeCode() {
        return employee.employeeCode();
    }

    public String fullName() {
        return employee.fullName();
    }

    /** Admin, HR or Finance: may see every submitted claim. */
    public boolean seesAll() {
        return admin || hr || finance;
    }
}
