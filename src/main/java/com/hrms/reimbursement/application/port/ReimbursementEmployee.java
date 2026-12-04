package com.hrms.reimbursement.application.port;

/** The few employee fields the reimbursement module needs. Keeps the Employee entity out of this module's logic. */
public record ReimbursementEmployee(Long id, String employeeCode, String fullName,
                                    String department, String grade, String managerCode) {
}
