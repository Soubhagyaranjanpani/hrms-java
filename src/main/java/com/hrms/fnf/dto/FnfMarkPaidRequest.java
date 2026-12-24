package com.hrms.fnf.dto;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class FnfMarkPaidRequest {
    /** Which payroll month (YYYY-MM) the settlement is credited into. Required. */
    private String payoutYearMonth;
}
