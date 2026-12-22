package com.hrms.loan_advance.dto;

import jakarta.validation.constraints.Pattern;
import lombok.Getter;
import lombok.Setter;

/**
 * Body of forecloseLoan. Optional on purpose: a foreclosure settlement isn't always
 * paid through payroll (it may be a one-off bank transfer as part of a Full & Final
 * settlement). Omit payoutYearMonth to close the loan without touching any payroll
 * record; supply it to deduct the settled amount from that month's payroll the same
 * way markEmiPaid does.
 */
@Getter
@Setter
public class ForecloseLoanRequest {

    @Pattern(regexp = "\\d{4}-\\d{2}", message = "payoutYearMonth must look like \"2026-04\"")
    private String payoutYearMonth;
}
