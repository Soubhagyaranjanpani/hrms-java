package com.hrms.reimbursement.dto;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/** One line of a claim's history: who did what, when, and the note they left. */
@Getter
@Setter
public class ClaimHistoryResponse {
    /** SUBMITTED, APPROVED, REJECTED, CANCELLED or PAID. */
    private String action;
    private String fromStatus;
    private String toStatus;
    private String actedByCode;
    private String actedByName;
    private String remarks;
    private LocalDateTime actedOn;
}
