package com.hrms.reimbursement.application.port;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Everything the reimbursement module needs from OTHER modules (employee, logged-in user).
 *
 * Today {@link com.hrms.reimbursement.infrastructure.ReimbursementEmployeeAdapter} implements this with
 * local repositories. If the module becomes its own microservice, only that adapter is replaced
 * (for example with a REST/Feign client); ReimbursementService does not change.
 */
public interface ReimbursementEmployeePort {

    /** The logged-in user. */
    ReimbursementEmployee currentEmployee();

    /** By employee code (what reimbursement_claim.emp_id stores). */
    Optional<ReimbursementEmployee> findByCode(String employeeCode);

    /** Batch lookup so lists need one query, not one per row. Key = employee code. */
    Map<String, ReimbursementEmployee> findByCodes(Collection<String> employeeCodes);

    /** Employee codes whose name or code contains the text (used by the Approvals page search). */
    List<String> searchEmployeeCodes(String text);

    /** Codes of the employees who report directly to this manager. */
    List<String> findTeamCodes(String managerCode);
}
