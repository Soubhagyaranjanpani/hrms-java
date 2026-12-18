package com.hrms.arrear.dto;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ArrearMarkPaidRequest {
    /** Which payroll month (YYYY-MM) to reflect this arrear into. Required. */
    private String payoutYearMonth;
}