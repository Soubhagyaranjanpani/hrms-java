package com.hrms.reimbursement.application;

import com.hrms.reimbursement.application.port.ReimbursementEmployee;
import com.hrms.reimbursement.domain.ClaimLine;
import com.hrms.reimbursement.domain.ClaimStatus;
import com.hrms.reimbursement.domain.ReimbursementClaim;
import com.hrms.reimbursement.domain.ReimbursementClaimLog;
import com.hrms.reimbursement.dto.ClaimHistoryResponse;
import com.hrms.reimbursement.dto.ClaimLineResponse;
import com.hrms.reimbursement.dto.ClaimResponse;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

/** Pure mapping: no database access. The service hands it the claim, lines and employee already loaded. */
@Component
public class ReimbursementMapper {

    /** Stored bill ids look like "<36 char uuid>_<original name>". */
    private static final int ATTACHMENT_PREFIX_LENGTH = 37;

    public static String refNo(Long claimId) {
        return claimId == null ? null : String.format("RC-%04d", claimId);
    }

    /** "3f2c...-uuid_taxi.pdf" -> "taxi.pdf". */
    public static String attachmentName(String fileId) {
        if (fileId == null) return null;
        return fileId.length() > ATTACHMENT_PREFIX_LENGTH && fileId.charAt(ATTACHMENT_PREFIX_LENGTH - 1) == '_'
                ? fileId.substring(ATTACHMENT_PREFIX_LENGTH)
                : fileId;
    }

    /** employee may be null if the employee record no longer exists; the claim fields are still returned. */
    public ClaimResponse toResponse(ReimbursementClaim c, ReimbursementEmployee employee, List<ClaimLine> lines) {
        ClaimResponse r = new ClaimResponse();
        fill(r, c, employee, lines);
        return r;
    }

    /** Copies the claim into any response type, so ClaimDetailsResponse can reuse it. */
    public void fill(ClaimResponse r, ReimbursementClaim c, ReimbursementEmployee employee, List<ClaimLine> lines) {
        r.setClaimId(c.getClaimId());
        r.setClaimRefNo(refNo(c.getClaimId()));

        r.setEmployeeCode(c.getEmpId());
        if (employee != null) {
            r.setEmployeeId(employee.id());
            r.setEmployeeName(employee.fullName());
            r.setDepartment(employee.department());
            r.setGrade(employee.grade());
        }

        r.setCategory(c.getCategory());
        r.setCategoryLabel(c.getCategory() != null ? c.getCategory().getLabel() : null);
        r.setProject(c.getProject());
        r.setTotalAmount(c.getTotalAmount());
        r.setSubmittedOn(c.getSubmittedOn());

        r.setLineCount(lines.size());
        r.setApprovedAmount(approvedTotal(lines));

        ClaimStatus status = c.getStatus();
        r.setStatus(status);
        r.setStatusLabel(status != null ? status.getLabel() : null);
        r.setWaitingOn(status != null ? status.approverTitle() : null);

        r.setPayoutMode(c.getPayoutMode());
        r.setPayoutModeLabel(c.getPayoutMode() != null ? c.getPayoutMode().getLabel() : null);
        r.setPayoutDate(c.getPayoutDate());

        r.setCreatedDate(c.getCreatedDate());
        r.setModifiedDate(c.getModifiedDate());
    }

    /** Sum of the approved amounts; null while no line has been reviewed yet. */
    public static BigDecimal approvedTotal(List<ClaimLine> lines) {
        boolean reviewed = lines.stream().anyMatch(l -> l.getApprovedAmount() != null);
        if (!reviewed) return null;
        return lines.stream()
                .map(ClaimLine::getApprovedAmount)
                .filter(a -> a != null)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public ClaimLineResponse toLineResponse(ClaimLine l) {
        ClaimLineResponse r = new ClaimLineResponse();
        r.setLineId(l.getLineId());
        r.setClaimId(l.getClaimId());
        r.setExpenseDate(l.getExpenseDate());
        r.setAmount(l.getAmount());
        r.setDescription(l.getDescription());
        r.setBillFile(l.getBillFile());
        r.setBillFileName(attachmentName(l.getBillFile()));
        r.setApprovedAmount(l.getApprovedAmount());
        r.setLineStatus(l.getLineStatus());
        r.setLineStatusLabel(l.getLineStatus() != null ? l.getLineStatus().getLabel() : null);
        r.setCreatedDate(l.getCreatedDate());
        r.setModifiedDate(l.getModifiedDate());
        return r;
    }

    public ClaimHistoryResponse toHistoryResponse(ReimbursementClaimLog log) {
        ClaimHistoryResponse r = new ClaimHistoryResponse();
        r.setAction(log.getAction());
        r.setFromStatus(log.getFromStatus());
        r.setToStatus(log.getToStatus());
        r.setActedByCode(log.getActedByCode());
        r.setActedByName(log.getActedByName());
        r.setRemarks(log.getRemarks());
        r.setActedOn(log.getCreatedDate());
        return r;
    }
}