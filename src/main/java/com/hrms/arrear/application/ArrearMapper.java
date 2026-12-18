package com.hrms.arrear.application;

import com.hrms.arrear.domain.ArrearRecord;
import com.hrms.arrear.dto.ArrearRecordResponse;
import org.springframework.stereotype.Component;

@Component
public class ArrearMapper {

    public ArrearRecordResponse toResponse(ArrearRecord a) {
        ArrearRecordResponse r = new ArrearRecordResponse();
        r.setId(a.getId());

        if (a.getEmployee() != null) {
            r.setEmployeeId(a.getEmployee().getId());
            r.setEmployeeCode(a.getEmployee().getEmployeeCode());
            r.setEmployeeName(a.getEmployee().getFullName());
            r.setDepartment(a.getEmployee().getDepartment() != null
                    ? a.getEmployee().getDepartment().getName() : null);
        }

        if (a.getPayRevision() != null) {
            r.setPayRevisionId(a.getPayRevision().getId());
            r.setPayRevisionOrderNumber(a.getPayRevision().getPayRevisionOrderNumber());
            r.setPayRevisionEffectiveDate(a.getPayRevision().getEffectiveDate());
        }

        r.setFromYearMonth(a.getFromYearMonth());
        r.setToYearMonth(a.getToYearMonth());
        r.setMonthsCount(a.getMonthsCount());
        r.setMonthlyDifference(a.getMonthlyDifference());
        r.setArrearAmount(a.getArrearAmount());
        r.setStatus(a.getStatus());
        r.setCalculatedOn(a.getCalculatedOn());
        r.setApprovedBy(a.getApprovedBy());
        r.setApprovedOn(a.getApprovedOn());
        r.setPayoutYearMonth(a.getPayoutYearMonth());
        r.setRemarks(a.getRemarks());
        return r;
    }
}