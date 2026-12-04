package com.hrms.reimbursement.dto;

import com.hrms.reimbursement.domain.ClaimCategory;
import com.hrms.reimbursement.domain.ClaimPayoutMode;
import com.hrms.reimbursement.domain.ClaimStatus;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** One claim as shown in lists and returned by every action. */
@Getter
@Setter
public class ClaimResponse {
    private Long claimId;
    /** e.g. RC-0012 */
    private String claimRefNo;

    private String employeeCode;
    private Long employeeId;
    private String employeeName;
    private String department;
    private String grade;

    private ClaimCategory category;
    private String categoryLabel;
    private String project;
    private LocalDate submittedOn;
    private int lineCount;

    /** What the employee claimed (sum of the lines). */
    private BigDecimal totalAmount;
    /** What was approved (sum of the approved amounts of the lines). Null until the claim has been reviewed. */
    private BigDecimal approvedAmount;

    private ClaimStatus status;
    private String statusLabel;
    /** "Reporting Manager" or "Finance" while the claim is pending, otherwise null. */
    private String waitingOn;
    /** true when it is the logged-in user's turn to approve or reject. */
    private boolean waitingOnMe;
    /** Reason given by whoever rejected the claim. */
    private String rejectionReason;

    private ClaimPayoutMode payoutMode;
    private String payoutModeLabel;
    private LocalDate payoutDate;

    private LocalDateTime createdDate;
    private LocalDateTime modifiedDate;
}