package com.hrms.reimbursement.application;

import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.payroll.domain.PayrollRecord;
import com.hrms.payroll.infrastructure.PayrollRepository;
import com.hrms.reimbursement.domain.ClaimLine;
import com.hrms.reimbursement.domain.ClaimPayoutMode;
import com.hrms.reimbursement.domain.ClaimStatus;
import com.hrms.reimbursement.domain.ReimbursementClaim;
import com.hrms.reimbursement.domain.ReimbursementClaimLog;
import com.hrms.reimbursement.dto.PayrollSyncResponse;
import com.hrms.reimbursement.infrastructure.ClaimLineRepository;
import com.hrms.reimbursement.infrastructure.ReimbursementClaimLogRepository;
import com.hrms.reimbursement.infrastructure.ReimbursementClaimRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Deliberately kept separate from ReimbursementService (already a large class) rather
 * than adding another responsibility to it. This is the one module that writes into
 * BOTH the reimbursement tables and PayrollRecord in a single transaction — a claim is
 * never marked PAID without the amount actually landing on a payroll record, and never
 * credited to payroll without the claim being marked PAID. Either both happen or neither
 * does (the whole method is @Transactional).
 *
 * Same caveat as BonusService/ArrearService.markPaid: this credits
 * PayrollRecord.otherEarnings (the closest existing generic earnings bucket — there is
 * no dedicated "reimbursement" field) but does NOT recompute grossEarnings/netSalary.
 * Whatever already rolls those totals up after a manual earnings edit needs to run again
 * for every employee touched by this sync.
 */
@Service
@RequiredArgsConstructor
public class ReimbursementPayrollSyncService {

    private final ReimbursementClaimRepository claimRepository;
    private final ClaimLineRepository lineRepository;
    private final ReimbursementClaimLogRepository logRepository;
    private final EmployeeRepository employeeRepository;
    private final PayrollRepository payrollRepository;
    private final ReimbursementAccessGuard guard;

    @Transactional
    public PayrollSyncResponse sync(String payoutYearMonth) {
        ReimbursementActor me = guard.currentActor();
        guard.assertSeesAll(me); // same gate as /payouts - HR/Finance/Admin only

        List<ReimbursementClaim> claims =
                claimRepository.findByStatusAndPayoutMode(ClaimStatus.APPROVED, ClaimPayoutMode.PAYROLL);

        PayrollSyncResponse result = new PayrollSyncResponse();
        result.setPayoutYearMonth(payoutYearMonth);
        if (claims.isEmpty()) return result;

        Map<String, List<ReimbursementClaim>> byEmployee =
                claims.stream().collect(Collectors.groupingBy(ReimbursementClaim::getEmpId));

        for (Map.Entry<String, List<ReimbursementClaim>> entry : byEmployee.entrySet()) {
            String empCode = entry.getKey();
            List<ReimbursementClaim> employeeClaims = entry.getValue();

            Employee employee = employeeRepository.findByEmployeeCode(empCode).orElse(null);
            if (employee == null) {
                result.getSkipped().add(empCode + ": employee not found");
                continue;
            }

            PayrollRecord payrollRecord = payrollRepository
                    .findByEmployee_IdAndYearMonthAndIsDeletedFalse(employee.getId(), payoutYearMonth)
                    .orElse(null);
            if (payrollRecord == null) {
                result.getSkipped().add(empCode + ": no payroll record for " + payoutYearMonth + " - generate it first");
                continue;
            }

            BigDecimal employeeTotal = BigDecimal.ZERO;
            for (ReimbursementClaim claim : employeeClaims) {
                List<ClaimLine> lines = lineRepository.findByClaimIdOrderByLineIdAsc(claim.getClaimId());
                BigDecimal approved = ReimbursementMapper.approvedTotal(lines);
                if (approved == null) approved = claim.getTotalAmount();
                employeeTotal = employeeTotal.add(approved);

                claim.setPayoutDate(LocalDate.now());
                markPaid(claim, me, "Paid via payroll run for " + payoutYearMonth);
                result.setClaimsMarkedPaid(result.getClaimsMarkedPaid() + 1);
            }

            double current = payrollRecord.getOtherEarnings() != null ? payrollRecord.getOtherEarnings() : 0.0;
            payrollRecord.setOtherEarnings(current + employeeTotal.doubleValue());
            payrollRepository.save(payrollRecord);

            result.setEmployeesCredited(result.getEmployeesCredited() + 1);
            result.setTotalAmount(result.getTotalAmount().add(employeeTotal));
        }

        return result;
    }

    /** Mirrors ReimbursementService's private move() helper - kept local so this class has no dependency on it. */
    private void markPaid(ReimbursementClaim claim, ReimbursementActor me, String remarks) {
        ClaimStatus previous = claim.getStatus();
        claim.setStatus(ClaimStatus.PAID);
        claim.setModifiedBy(me.employeeCode());
        claimRepository.save(claim);

        ReimbursementClaimLog logEntry = new ReimbursementClaimLog();
        logEntry.setClaimId(claim.getClaimId());
        logEntry.setAction("PAYROLL_SYNC");
        logEntry.setFromStatus(previous != null ? previous.getLabel() : null);
        logEntry.setToStatus(ClaimStatus.PAID.getLabel());
        logEntry.setActedByCode(me.employeeCode());
        logEntry.setActedByName(me.fullName());
        logEntry.setRemarks(remarks);
        logRepository.save(logEntry);
    }
}