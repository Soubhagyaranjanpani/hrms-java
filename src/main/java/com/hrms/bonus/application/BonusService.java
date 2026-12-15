package com.hrms.bonus.application;

import com.hrms.bonus.domain.BonusRecord;
import com.hrms.bonus.domain.BonusStatus;
import com.hrms.bonus.dto.BonusCalculateRequest;
import com.hrms.bonus.dto.BonusRecordResponse;
import com.hrms.bonus.infrastructure.BonusRecordRepository;
import com.hrms.common.utils.CurrentUser;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.payroll.application.SalaryConfigService;
import com.hrms.payroll.domain.PayrollRecord;
import com.hrms.payroll.infrastructure.PayrollRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Config keys read from the existing salary_configurations table
 * (seed these via POST /api/payroll/config, or the defaults below apply):
 *   bonus.statutory.min.percent   default 8.33
 *   bonus.statutory.max.percent   default 20.0
 *   bonus.eligibility.wage.ceiling default 21000.0  (monthly, avg basic+DA)
 *   bonus.calculation.wage.ceiling default 7000.0   (monthly, per-month cap)
 */
@Service
@RequiredArgsConstructor
public class BonusService {

    private static final double DEFAULT_MIN_PERCENT = 8.33;
    private static final double DEFAULT_MAX_PERCENT = 20.0;
    private static final double DEFAULT_ELIGIBILITY_CEILING = 21000.0;
    private static final double DEFAULT_CALCULATION_CEILING = 7000.0;

    private final BonusRecordRepository bonusRepository;
    private final PayrollRepository payrollRepository;
    private final EmployeeRepository employeeRepository;
    private final SalaryConfigService configService;
    private final BonusEligibilityCalculator calculator;
    private final BonusMapper mapper;
    private final CurrentUser currentUser;

    @Transactional
    public List<BonusRecordResponse> calculate(BonusCalculateRequest req) {
        String[] range = financialYearToMonthRange(req.getFinancialYear());
        String fromYm = range[0], toYm = range[1];

        List<Long> employeeIds = req.getEmployeeId() != null
                ? List.of(req.getEmployeeId())
                : payrollRepository.findDistinctEmployeeIdsInRange(fromYm, toYm);

        double minPercent = configOrDefault("bonus.statutory.min.percent", DEFAULT_MIN_PERCENT);
        double maxPercent = configOrDefault("bonus.statutory.max.percent", DEFAULT_MAX_PERCENT);
        double eligibilityCeiling = configOrDefault("bonus.eligibility.wage.ceiling", DEFAULT_ELIGIBILITY_CEILING);
        double calculationCeiling = configOrDefault("bonus.calculation.wage.ceiling", DEFAULT_CALCULATION_CEILING);
        double requestedPercent = req.getBonusPercent() != null ? req.getBonusPercent() : 0;

        return employeeIds.stream()
                .map(empId -> calculateOne(empId, req.getFinancialYear(), fromYm, toYm,
                        requestedPercent, minPercent, maxPercent, eligibilityCeiling, calculationCeiling))
                .filter(r -> r != null)
                .map(mapper::toResponse)
                .toList();
    }

    private BonusRecord calculateOne(Long employeeId, String financialYear, String fromYm, String toYm,
                                     double requestedPercent, double minPercent, double maxPercent,
                                     double eligibilityCeiling, double calculationCeiling) {

        BonusRecord existing = bonusRepository.findByEmployee_IdAndFinancialYear(employeeId, financialYear)
                .orElse(null);

        // Don't silently overwrite a bonus that's already been approved/paid.
        if (existing != null && existing.getStatus() != BonusStatus.CALCULATED
                && existing.getStatus() != BonusStatus.NOT_ELIGIBLE) {
            return existing;
        }

        List<PayrollRecord> records = payrollRepository
                .findByEmployee_IdAndYearMonthBetweenAndIsDeletedFalse(employeeId, fromYm, toYm);
        if (records.isEmpty()) return null;

        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found: " + employeeId));

        var result = calculator.calculate(records, requestedPercent, minPercent, maxPercent,
                eligibilityCeiling, calculationCeiling);

        BonusRecord record = existing != null ? existing : new BonusRecord();
        record.setEmployee(employee);
        record.setFinancialYear(financialYear);
        record.setEligibleWage(result.averageMonthlyWage());
        record.setCalculationBase(result.calculationBase());
        record.setBonusPercent(result.appliedPercent());
        record.setBonusAmount(result.bonusAmount());
        record.setMonthsConsidered(result.monthsConsidered());
        record.setStatus(result.eligible() ? BonusStatus.CALCULATED : BonusStatus.NOT_ELIGIBLE);
        record.setRemarks(result.eligible() ? null
                : "Average monthly wage exceeds the eligibility ceiling (" + eligibilityCeiling + ")");

        return bonusRepository.save(record);
    }

    @Transactional
    public BonusRecordResponse approve(Long id, String remarks) {
        BonusRecord record = requireStatus(id, BonusStatus.CALCULATED, "approve");
        record.setStatus(BonusStatus.APPROVED);
        record.setApprovedBy(currentUser.getEmployee().getEmployeeCode());
        record.setApprovedOn(LocalDateTime.now());
        if (remarks != null) record.setRemarks(remarks);
        return mapper.toResponse(bonusRepository.save(record));
    }

    @Transactional
    public BonusRecordResponse reject(Long id, String remarks) {
        BonusRecord record = requireStatus(id, BonusStatus.CALCULATED, "reject");
        record.setStatus(BonusStatus.REJECTED);
        record.setApprovedBy(currentUser.getEmployee().getEmployeeCode());
        record.setApprovedOn(LocalDateTime.now());
        record.setRemarks(remarks);
        return mapper.toResponse(bonusRepository.save(record));
    }

    /**
     * Marks the bonus as paid and copies the amount into that month's PayrollRecord.
     * NOTE: this only sets PayrollRecord.bonusAmount — it does NOT recompute
     * grossEarnings/netSalary on that record. Whatever your existing payroll
     * processing flow uses to roll earnings fields into totals (ProcessPayrollUseCase /
     * UpdatePayrollRecordUseCase) needs to run afterward for that month, the same way
     * it would after any other manual earnings edit. Wire that call in explicitly
     * rather than assume it happens here.
     */
    @Transactional
    public BonusRecordResponse markPaid(Long id, String payoutYearMonth) {
        BonusRecord record = requireStatus(id, BonusStatus.APPROVED, "mark as paid");

        PayrollRecord payrollRecord = payrollRepository
                .findByEmployee_IdAndYearMonthAndIsDeletedFalse(record.getEmployee().getId(), payoutYearMonth)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "No payroll record found for employee " + record.getEmployee().getEmployeeCode()
                                + " in " + payoutYearMonth + " — generate it first"));

        payrollRecord.setBonusAmount(record.getBonusAmount());
        payrollRepository.save(payrollRecord);

        record.setStatus(BonusStatus.PAID);
        record.setPayoutYearMonth(payoutYearMonth);
        return mapper.toResponse(bonusRepository.save(record));
    }

    @Transactional(readOnly = true)
    public List<BonusRecordResponse> getMyBonuses() {
        Long employeeId = currentUser.getEmployee().getId();
        return bonusRepository.findByEmployee_IdOrderByFinancialYearDesc(employeeId)
                .stream().map(mapper::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<BonusRecordResponse> getByEmployee(Long employeeId) {
        return bonusRepository.findByEmployee_IdOrderByFinancialYearDesc(employeeId)
                .stream().map(mapper::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<BonusRecordResponse> list(String financialYear, BonusStatus status) {
        List<BonusRecord> records;
        if (financialYear != null && status != null) {
            records = bonusRepository.findByFinancialYearAndStatus(financialYear, status);
        } else if (financialYear != null) {
            records = bonusRepository.findByFinancialYear(financialYear);
        } else {
            records = bonusRepository.findAll();
        }
        return records.stream().map(mapper::toResponse).toList();
    }

    private BonusRecord requireStatus(Long id, BonusStatus required, String action) {
        BonusRecord record = bonusRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Bonus record not found: " + id));
        if (record.getStatus() != required) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot " + action + " a bonus record in status " + record.getStatus());
        }
        return record;
    }

    private double configOrDefault(String key, double fallback) {
        Double value = configService.getValue(key);
        return value != null ? value : fallback;
    }

    /** "2025-26" -> {"2025-04", "2026-03"} (Indian financial year, April-March). */
    private String[] financialYearToMonthRange(String financialYear) {
        String[] parts = financialYear != null ? financialYear.split("-") : new String[0];
        if (parts.length != 2) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "financialYear must look like \"2025-26\"");
        }
        int startYear = Integer.parseInt(parts[0]);
        int endYear = startYear + 1;
        return new String[] { startYear + "-04", endYear + "-03" };
    }
}