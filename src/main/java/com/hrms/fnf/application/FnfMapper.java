package com.hrms.fnf.application;

import com.hrms.fnf.domain.FullAndFinalSettlement;
import com.hrms.fnf.dto.FullAndFinalSettlementResponse;
import org.springframework.stereotype.Component;

@Component
public class FnfMapper {

    public FullAndFinalSettlementResponse toResponse(FullAndFinalSettlement f) {
        FullAndFinalSettlementResponse r = new FullAndFinalSettlementResponse();
        r.setId(f.getId());

        if (f.getEmployee() != null) {
            r.setEmployeeId(f.getEmployee().getId());
            r.setEmployeeCode(f.getEmployee().getEmployeeCode());
            r.setEmployeeName(f.getEmployee().getFullName());
            r.setDepartment(f.getEmployee().getDepartment() != null ? f.getEmployee().getDepartment().getName() : null);
        }

        r.setLastWorkingDay(f.getLastWorkingDay());
        r.setYearsOfService(f.getYearsOfService());
        r.setLastDrawnBasicPlusDa(f.getLastDrawnBasicPlusDa());

        r.setLeaveBalanceDays(f.getLeaveBalanceDays());
        r.setLeaveEncashmentAmount(f.getLeaveEncashmentAmount());

        r.setGratuityEligible(f.getGratuityEligible());
        r.setGratuityAmount(f.getGratuityAmount());

        r.setPendingReimbursementAmount(f.getPendingReimbursementAmount());
        r.setOutstandingLoanBalance(f.getOutstandingLoanBalance());

        r.setNoticePeriodShortfallDays(f.getNoticePeriodShortfallDays());
        r.setNoticePeriodShortfallAmount(f.getNoticePeriodShortfallAmount());

        r.setGrossSettlementAmount(f.getGrossSettlementAmount());
        r.setTotalDeductions(f.getTotalDeductions());
        r.setNetSettlementAmount(f.getNetSettlementAmount());

        r.setStatus(f.getStatus());
        r.setCalculatedOn(f.getCalculatedOn());
        r.setApprovedBy(f.getApprovedBy());
        r.setPayoutYearMonth(f.getPayoutYearMonth());
        r.setRemarks(f.getRemarks());
        return r;
    }
}
