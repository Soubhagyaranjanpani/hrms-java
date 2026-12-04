package com.hrms.reimbursement.dto;

import com.hrms.reimbursement.domain.ClaimLineStatus;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** One expense line of a claim. */
@Getter
@Setter
public class ClaimLineResponse {
    private Long lineId;
    private Long claimId;
    private LocalDate expenseDate;
    private BigDecimal amount;
    private String description;
    /** File id of the bill; use GET /attachments/{fileId} to open it. */
    private String billFile;
    /** Readable name of the bill, e.g. "taxi.pdf". */
    private String billFileName;
    /** Null until the claim has been reviewed. */
    private BigDecimal approvedAmount;
    private ClaimLineStatus lineStatus;
    private String lineStatusLabel;
    private LocalDateTime createdDate;
    private LocalDateTime modifiedDate;
}