package com.hrms.reimbursement.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/** The manager's decision for one line of a PARTIAL approval. */
@Getter
@Setter
public class ClaimLineDecision {

    @NotNull(message = "lineId is required")
    private Long lineId;

    /** 0 up to the claimed amount of the line. 0 rejects the line. */
    @NotNull(message = "approvedAmount is required")
    @DecimalMin(value = "0.00", message = "approvedAmount cannot be negative")
    @Digits(integer = 10, fraction = 2, message = "approvedAmount can have at most 10 digits and 2 decimals")
    private BigDecimal approvedAmount;
}