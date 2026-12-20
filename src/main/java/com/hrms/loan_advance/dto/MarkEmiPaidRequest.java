package com.hrms.loan_advance.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/** Body of markEmiPaid. */
@Getter
@Setter
public class MarkEmiPaidRequest {

    @NotNull(message = "EMI number is required")
    @Min(value = 1, message = "EMI number must be 1 or more")
    private Integer emiNo;

    /**
     * Which payroll month (YYYY-MM) actually deducted this EMI. Required - this is
     * what makes markEmiPaid a real payroll deduction instead of just a status flag:
     * the amount is credited into that month's PayrollRecord.loanDeduction.
     */
    @NotBlank(message = "payoutYearMonth is required")
    @Pattern(regexp = "\\d{4}-\\d{2}", message = "payoutYearMonth must look like \"2026-04\"")
    private String payoutYearMonth;

    /** Payslip the deduction appeared on, e.g. PS-2026-12-EMP444766. */
    @Size(max = 50, message = "Payslip reference is too long")
    private String payslipRef;
}