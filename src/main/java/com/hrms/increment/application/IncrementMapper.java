package com.hrms.increment.application;

import com.hrms.increment.domain.IncrementCycle;
import com.hrms.increment.domain.IncrementProposal;
import com.hrms.increment.dto.IncrementCycleResponse;
import com.hrms.increment.dto.IncrementProposalResponse;
import org.springframework.stereotype.Component;

@Component
public class IncrementMapper {

    public IncrementCycleResponse toResponse(IncrementCycle c) {
        IncrementCycleResponse r = new IncrementCycleResponse();
        r.setId(c.getId());
        r.setCycleName(c.getCycleName());
        r.setEffectiveDate(c.getEffectiveDate());
        if (c.getReason() != null) {
            r.setReasonId(c.getReason().getId());
            r.setReasonName(c.getReason().getName());
        }
        r.setDefaultIncrementPercent(c.getDefaultIncrementPercent());
        r.setStatus(c.getStatus());
        return r;
    }

    public IncrementProposalResponse toResponse(IncrementProposal p) {
        IncrementProposalResponse r = new IncrementProposalResponse();
        r.setId(p.getId());

        if (p.getCycle() != null) {
            r.setCycleId(p.getCycle().getId());
            r.setCycleName(p.getCycle().getCycleName());
        }

        if (p.getEmployee() != null) {
            r.setEmployeeId(p.getEmployee().getId());
            r.setEmployeeCode(p.getEmployee().getEmployeeCode());
            r.setEmployeeName(p.getEmployee().getFullName());
            r.setDepartment(p.getEmployee().getDepartment() != null
                    ? p.getEmployee().getDepartment().getName() : null);
        }

        r.setCurrentPayScaleMin(p.getCurrentPayScaleMin());
        r.setCurrentPayScaleMax(p.getCurrentPayScaleMax());
        r.setIncrementPercent(p.getIncrementPercent());
        r.setNewPayScaleMin(p.getNewPayScaleMin());
        r.setNewPayScaleMax(p.getNewPayScaleMax());
        r.setIncrementAmount(p.getIncrementAmount());
        r.setStatus(p.getStatus());
        r.setPayRevisionId(p.getPayRevisionId());
        r.setApprovedBy(p.getApprovedBy());
        r.setRemarks(p.getRemarks());
        return r;
    }
}
