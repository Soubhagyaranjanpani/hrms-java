package com.hrms.reimbursement.dto;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
public class PayrollSyncResponse {
    private String payoutYearMonth;
    private int employeesCredited;
    private int claimsMarkedPaid;
    private BigDecimal totalAmount = BigDecimal.ZERO;
    private List<String> skipped = new ArrayList<>(); // "EMP-1042: no payroll record for 2026-04"
}