package com.hrms.bonus.application;

import com.hrms.bonus.domain.BonusRecord;
import com.hrms.bonus.dto.BonusRecordResponse;
import org.springframework.stereotype.Component;

@Component
public class BonusMapper {

    public BonusRecordResponse toResponse(BonusRecord b) {
        BonusRecordResponse r = new BonusRecordResponse();
        r.setId(b.getId());

        if (b.getEmployee() != null) {
            r.setEmployeeId(b.getEmployee().getId());
            r.setEmployeeCode(b.getEmployee().getEmployeeCode());
            r.setEmployeeName(b.getEmployee().getFullName());
            r.setDepartment(b.getEmployee().getDepartment() != null
                    ? b.getEmployee().getDepartment().getName() : null);
        }

        r.setFinancialYear(b.getFinancialYear());
        r.setEligibleWage(b.getEligibleWage());
        r.setCalculationBase(b.getCalculationBase());
        r.setBonusPercent(b.getBonusPercent());
        r.setBonusAmount(b.getBonusAmount());
        r.setMonthsConsidered(b.getMonthsConsidered());
        r.setStatus(b.getStatus());
        r.setCalculatedOn(b.getCalculatedOn());
        r.setApprovedBy(b.getApprovedBy());
        r.setApprovedOn(b.getApprovedOn());
        r.setPayoutYearMonth(b.getPayoutYearMonth());
        r.setRemarks(b.getRemarks());
        return r;
    }
}