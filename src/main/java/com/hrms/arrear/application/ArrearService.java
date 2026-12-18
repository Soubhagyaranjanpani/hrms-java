package com.hrms.arrear.application;

import com.hrms.arrear.domain.ArrearRecord;
import com.hrms.arrear.domain.ArrearStatus;
import com.hrms.arrear.dto.ArrearCalculateRequest;
import com.hrms.arrear.dto.ArrearRecordResponse;
import com.hrms.arrear.infrastructure.ArrearRecordRepository;
import com.hrms.common.utils.CurrentUser;
import com.hrms.payrevision.domain.PayRevisionRecord;
import com.hrms.payrevision.infrastructure.PayRevisionRepository;
import com.hrms.payroll.domain.PayrollRecord;
import com.hrms.payroll.infrastructure.PayrollRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Arrears are always tied to a specific PayRevisionRecord — this is the one module
 * in the payroll feature set that doesn't stand alone, by design: an arrear only
 * exists because a pay revision was applied with a retroactive effective date.
 */
@Service
@RequiredArgsConstructor
public class ArrearService {

    private static final DateTimeFormatter YM = DateTimeFormatter.ofPattern("yyyy-MM");

    private final ArrearRecordRepository arrearRepository;
    private final PayRevisionRepository payRevisionRepository;
    private final PayrollRepository payrollRepository;
    private final ArrearCalculator calculator;
    private final ArrearMapper mapper;
    private final CurrentUser currentUser;

    @Transactional
    public ArrearRecordResponse calculate(ArrearCalculateRequest req) {
        if (req.getPayRevisionId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "payRevisionId is required");
        }
        PayRevisionRecord revision = payRevisionRepository.findById(req.getPayRevisionId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Pay revision not found: " + req.getPayRevisionId()));

        if (revision.getEffectiveDate() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Pay revision " + revision.getId() + " has no effectiveDate — cannot compute an arrear window");
        }

        ArrearRecord existing = arrearRepository.findByPayRevision_Id(revision.getId()).orElse(null);
        if (existing != null && existing.getStatus() != ArrearStatus.CALCULATED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "An arrear for this pay revision already exists in status " + existing.getStatus()
                            + " — it won't be recalculated automatically");
        }

        String fromYm = revision.getEffectiveDate().format(YM);
        double monthlyDifference = revision.getIncrementAmount() != null ? revision.getIncrementAmount() : 0.0;

        var result = calculator.calculate(fromYm, req.getThroughYearMonth(), monthlyDifference);

        ArrearRecord record = existing != null ? existing : new ArrearRecord();
        record.setEmployee(revision.getEmployee());
        record.setPayRevision(revision);
        record.setFromYearMonth(fromYm);
        record.setToYearMonth(req.getThroughYearMonth());
        record.setMonthsCount(result.monthsCount());
        record.setMonthlyDifference(monthlyDifference);
        record.setArrearAmount(result.arrearAmount());
        record.setStatus(ArrearStatus.CALCULATED);

        return mapper.toResponse(arrearRepository.save(record));
    }

    @Transactional
    public ArrearRecordResponse approve(Long id, String remarks) {
        ArrearRecord record = requireStatus(id, ArrearStatus.CALCULATED, "approve");
        record.setStatus(ArrearStatus.APPROVED);
        record.setApprovedBy(currentUser.getEmployee().getEmployeeCode());
        record.setApprovedOn(LocalDateTime.now());
        if (remarks != null) record.setRemarks(remarks);
        return mapper.toResponse(arrearRepository.save(record));
    }

    @Transactional
    public ArrearRecordResponse reject(Long id, String remarks) {
        ArrearRecord record = requireStatus(id, ArrearStatus.CALCULATED, "reject");
        record.setStatus(ArrearStatus.REJECTED);
        record.setApprovedBy(currentUser.getEmployee().getEmployeeCode());
        record.setApprovedOn(LocalDateTime.now());
        record.setRemarks(remarks);
        return mapper.toResponse(arrearRepository.save(record));
    }

    /**
     * Same integration boundary as BonusService.markPaid: this sets
     * PayrollRecord.arrears for the given month only. It does NOT recompute
     * grossEarnings/netSalary — whatever your payroll processing flow uses to
     * roll earnings into totals needs to run again for that employee+month.
     */
    @Transactional
    public ArrearRecordResponse markPaid(Long id, String payoutYearMonth) {
        ArrearRecord record = requireStatus(id, ArrearStatus.APPROVED, "mark as paid");

        PayrollRecord payrollRecord = payrollRepository
                .findByEmployee_IdAndYearMonthAndIsDeletedFalse(record.getEmployee().getId(), payoutYearMonth)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "No payroll record found for employee " + record.getEmployee().getEmployeeCode()
                                + " in " + payoutYearMonth + " — generate it first"));

        payrollRecord.setArrears(record.getArrearAmount());
        payrollRepository.save(payrollRecord);

        record.setStatus(ArrearStatus.PAID);
        record.setPayoutYearMonth(payoutYearMonth);
        return mapper.toResponse(arrearRepository.save(record));
    }

    @Transactional(readOnly = true)
    public List<ArrearRecordResponse> getMyArrears() {
        Long employeeId = currentUser.getEmployee().getId();
        return arrearRepository.findByEmployee_IdOrderByFromYearMonthDesc(employeeId)
                .stream().map(mapper::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<ArrearRecordResponse> getByEmployee(Long employeeId) {
        return arrearRepository.findByEmployee_IdOrderByFromYearMonthDesc(employeeId)
                .stream().map(mapper::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<ArrearRecordResponse> list(ArrearStatus status) {
        List<ArrearRecord> records = status != null
                ? arrearRepository.findByStatus(status)
                : arrearRepository.findAll();
        return records.stream().map(mapper::toResponse).toList();
    }

    private ArrearRecord requireStatus(Long id, ArrearStatus required, String action) {
        ArrearRecord record = arrearRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Arrear record not found: " + id));
        if (record.getStatus() != required) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot " + action + " an arrear record in status " + record.getStatus());
        }
        return record;
    }
}