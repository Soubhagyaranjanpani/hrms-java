package com.hrms.reimbursement.infrastructure;

import com.hrms.common.utils.CurrentUser;
import com.hrms.employee.domain.Employee;
import com.hrms.reimbursement.application.port.ReimbursementEmployee;
import com.hrms.reimbursement.application.port.ReimbursementEmployeePort;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * In-process implementation of {@link ReimbursementEmployeePort}: the ONLY class in the reimbursement
 * module that touches the employee module. Replace it to move the module out of this app.
 */
@Component
@RequiredArgsConstructor
public class ReimbursementEmployeeAdapter implements ReimbursementEmployeePort {

    private static final int MAX_SEARCH_RESULTS = 100;

    private final CurrentUser currentUser;
    private final ReimbursementEmployeeLookup employeeLookup;

    @Override
    public ReimbursementEmployee currentEmployee() {
        return toReimbursementEmployee(currentUser.getEmployee());
    }

    @Override
    public Optional<ReimbursementEmployee> findByCode(String employeeCode) {
        return employeeLookup.findByEmployeeCode(employeeCode).map(this::toReimbursementEmployee);
    }

    @Override
    public Map<String, ReimbursementEmployee> findByCodes(Collection<String> employeeCodes) {
        if (employeeCodes == null || employeeCodes.isEmpty()) return Map.of();
        return employeeLookup.findByEmployeeCodeIn(employeeCodes).stream()
                .map(this::toReimbursementEmployee)
                .collect(Collectors.toMap(ReimbursementEmployee::employeeCode, Function.identity(), (a, b) -> a));
    }

    @Override
    public List<String> searchEmployeeCodes(String text) {
        if (text == null || text.isBlank()) return List.of();
        return employeeLookup.searchEmployeeCodes(text.trim(), PageRequest.of(0, MAX_SEARCH_RESULTS));
    }

    @Override
    public List<String> findTeamCodes(String managerCode) {
        if (managerCode == null || managerCode.isBlank()) return List.of();
        return employeeLookup.findTeamCodes(managerCode);
    }

    private ReimbursementEmployee toReimbursementEmployee(Employee e) {
        return new ReimbursementEmployee(
                e.getId(),
                e.getEmployeeCode(),
                e.getFullName(),
                e.getDepartment() != null ? e.getDepartment().getName() : null,
                e.getGrade() != null ? e.getGrade().getName() : null,
                e.getManager() != null ? e.getManager().getEmployeeCode() : null);
    }
}
