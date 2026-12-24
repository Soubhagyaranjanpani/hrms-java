package com.hrms.fnf.application;

import com.hrms.common.utils.CurrentUser;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.fnf.domain.FnfStatus;
import com.hrms.fnf.domain.FullAndFinalSettlement;
import com.hrms.fnf.dto.FullAndFinalSettlementResponse;
import com.hrms.fnf.dto.InitiateFnfRequest;
import com.hrms.fnf.infrastructure.FullAndFinalSettlementRepository;
import com.hrms.leave.domain.LeaveBalance;
import com.hrms.leave.infrastructure.LeaveBalanceRepository;
import com.hrms.loan_advance.infrastructure.LoanAdvanceRepository;
import com.hrms.payroll.domain.PayrollRecord;
import com.hrms.payroll.infrastructure.PayrollRepository;
import com.hrms.reimbursement.application.ReimbursementMapper;
import com.hrms.reimbursement.domain.ClaimLine;
import com.hrms.reimbursement.domain.ClaimStatus;
import com.hrms.reimbursement.domain.ReimbursementClaim;
import com.hrms.reimbursement.infrastructure.ClaimLineRepository;
import com.hrms.reimbursement.infrastructure.ReimbursementClaimRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
@RequiredArgsConstructor
public class FullAndFinalSettlementService {

    private static final long NO_LOAN_TO_EXCLUDE = -1L;

    private final FullAndFinalSettlementRepository fnfRepository;
    private final EmployeeRepository employeeRepository;
    private final LeaveBalanceRepository leaveBalanceRepository;
    private final PayrollRepository payrollRepository;
    private final LoanAdvanceRepository loanAdvanceRepository;
    private final ReimbursementClaimRepository claimRepository;
    private final ClaimLineRepository lineRepository;
    private final FnfCalculator calculator;
    private final FnfMapper mapper;
    private final CurrentUser currentUser;

    @Transactional
    public FullAndFinalSettlementResponse initiate(InitiateFnfRequest req) {
        Employee employee = employeeRepository.findById(req.getEmployeeId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found: " + req.getEmployeeId()));

        boolean alreadySettled = fnfRepository.findByEmployee_IdOrderByIdDesc(employee.getId()).stream()
                .anyMatch(f -> f.getStatus() == FnfStatus.APPROVED || f.getStatus() == FnfStatus.PAID);
        if (alreadySettled) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This employee already has an approved or paid settlement");
        }

        if (employee.getJoiningDate() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Employee has no joiningDate on file - years of service cannot be computed");
        }
        long daysServed = ChronoUnit.DAYS.between(employee.getJoiningDate(), req.getLastWorkingDay());
        double yearsOfService = daysServed / 365.25;

        double lastDrawnBasicPlusDa = latestBasicPlusDa(employee.getId());
        double leaveBalanceDays = leaveBalanceRepository
                .findByEmployeeAndYear(employee, req.getLastWorkingDay().getYear())
                .stream().mapToDouble(LeaveBalance::getRemaining).sum();

        FnfCalculator.Result result = calculator.calculate(lastDrawnBasicPlusDa, yearsOfService, leaveBalanceDays);

        double pendingReimbursement = claimRepository
                .findByEmpIdAndStatus(employee.getEmployeeCode(), ClaimStatus.APPROVED)
                .stream()
                .map(this::approvedTotalFor)
                .mapToDouble(BigDecimal::doubleValue)
                .sum();

        double outstandingLoan = loanAdvanceRepository
                .outstandingBalance(employee.getEmployeeCode(), NO_LOAN_TO_EXCLUDE)
                .doubleValue();

        int shortfallDays = req.getNoticePeriodShortfallDays() != null ? req.getNoticePeriodShortfallDays() : 0;
        double perDayRate = lastDrawnBasicPlusDa / 30.0;
        double noticeShortfallAmount = Math.round(perDayRate * shortfallDays * 100.0) / 100.0;

        double gross = result.leaveEncashmentAmount() + result.gratuityAmount() + pendingReimbursement;
        double deductions = outstandingLoan + noticeShortfallAmount;
        double net = gross - deductions;

        FullAndFinalSettlement fnf = new FullAndFinalSettlement();
        fnf.setEmployee(employee);
        fnf.setLastWorkingDay(req.getLastWorkingDay());
        fnf.setYearsOfService(Math.round(yearsOfService * 100.0) / 100.0);
        fnf.setLastDrawnBasicPlusDa(lastDrawnBasicPlusDa);
        fnf.setLeaveBalanceDays(leaveBalanceDays);
        fnf.setLeaveEncashmentAmount(result.leaveEncashmentAmount());
        fnf.setGratuityEligible(result.gratuityEligible());
        fnf.setGratuityAmount(result.gratuityAmount());
        fnf.setPendingReimbursementAmount(pendingReimbursement);
        fnf.setOutstandingLoanBalance(outstandingLoan);
        fnf.setNoticePeriodShortfallDays(shortfallDays);
        fnf.setNoticePeriodShortfallAmount(noticeShortfallAmount);
        fnf.setGrossSettlementAmount(Math.round(gross * 100.0) / 100.0);
        fnf.setTotalDeductions(Math.round(deductions * 100.0) / 100.0);
        fnf.setNetSettlementAmount(Math.round(net * 100.0) / 100.0);
        fnf.setStatus(FnfStatus.CALCULATED);

        return mapper.toResponse(fnfRepository.save(fnf));
    }

    @Transactional
    public FullAndFinalSettlementResponse approve(Long id, String remarks) {
        FullAndFinalSettlement fnf = requireStatus(id, FnfStatus.CALCULATED, "approve");
        fnf.setStatus(FnfStatus.APPROVED);
        fnf.setApprovedBy(currentUser.getEmployee().getEmployeeCode());
        fnf.setApprovedOn(LocalDateTime.now());
        if (remarks != null) fnf.setRemarks(remarks);
        return mapper.toResponse(fnfRepository.save(fnf));
    }

    @Transactional
    public FullAndFinalSettlementResponse reject(Long id, String remarks) {
        FullAndFinalSettlement fnf = requireStatus(id, FnfStatus.CALCULATED, "reject");
        fnf.setStatus(FnfStatus.REJECTED);
        fnf.setApprovedBy(currentUser.getEmployee().getEmployeeCode());
        fnf.setApprovedOn(LocalDateTime.now());
        fnf.setRemarks(remarks);
        return mapper.toResponse(fnfRepository.save(fnf));
    }

    /**
     * Same integration boundary as Bonus/Arrear/Loan markPaid: credits
     * PayrollRecord.otherEarnings with the NET settlement amount (it can be negative
     * if deductions exceed gross - that's a real possibility on exit, e.g. a large
     * outstanding loan, and is intentionally not clamped to zero here) for the given
     * month, and does NOT recompute grossEarnings/netSalary beyond what compute()
     * already does on save.
     */
    @Transactional
    public FullAndFinalSettlementResponse markPaid(Long id, String payoutYearMonth) {
        FullAndFinalSettlement fnf = requireStatus(id, FnfStatus.APPROVED, "mark as paid");

        PayrollRecord payrollRecord = payrollRepository
                .findByEmployee_IdAndYearMonthAndIsDeletedFalse(fnf.getEmployee().getId(), payoutYearMonth)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "No payroll record found for employee " + fnf.getEmployee().getEmployeeCode()
                                + " in " + payoutYearMonth + " - generate it first"));

        double current = payrollRecord.getOtherEarnings() != null ? payrollRecord.getOtherEarnings() : 0.0;
        payrollRecord.setOtherEarnings(current + fnf.getNetSettlementAmount());
        payrollRepository.save(payrollRecord);

        fnf.setStatus(FnfStatus.PAID);
        fnf.setPayoutYearMonth(payoutYearMonth);
        return mapper.toResponse(fnfRepository.save(fnf));
    }

    @Transactional(readOnly = true)
    public List<FullAndFinalSettlementResponse> getMySettlements() {
        Long employeeId = currentUser.getEmployee().getId();
        return fnfRepository.findByEmployee_IdOrderByIdDesc(employeeId).stream().map(mapper::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<FullAndFinalSettlementResponse> getByEmployee(Long employeeId) {
        return fnfRepository.findByEmployee_IdOrderByIdDesc(employeeId).stream().map(mapper::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<FullAndFinalSettlementResponse> list(FnfStatus status) {
        List<FullAndFinalSettlement> records = status != null ? fnfRepository.findByStatus(status) : fnfRepository.findAll();
        return records.stream().map(mapper::toResponse).toList();
    }

    private double latestBasicPlusDa(Long employeeId) {
        List<PayrollRecord> history = payrollRepository.findByEmployee_IdAndIsDeletedFalseOrderByYearMonthDesc(employeeId);
        if (history.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Employee has no payroll history - cannot determine last drawn salary");
        }
        PayrollRecord latest = history.get(0);
        double basic = latest.getBasicSalary() != null ? latest.getBasicSalary() : 0.0;
        double da = latest.getDearnessAllowance() != null ? latest.getDearnessAllowance() : 0.0;
        return basic + da;
    }

    private BigDecimal approvedTotalFor(ReimbursementClaim claim) {
        List<ClaimLine> lines = lineRepository.findByClaimIdOrderByLineIdAsc(claim.getClaimId());
        BigDecimal approved = ReimbursementMapper.approvedTotal(lines);
        return approved != null ? approved : claim.getTotalAmount();
    }

    private FullAndFinalSettlement requireStatus(Long id, FnfStatus required, String action) {
        FullAndFinalSettlement fnf = fnfRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Settlement not found: " + id));
        if (fnf.getStatus() != required) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot " + action + " a settlement in status " + fnf.getStatus());
        }
        return fnf;
    }
}
