package com.hrms.bonus.dto;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class BonusMarkPaidRequest {
    /** Which payroll month (YYYY-MM) to reflect this bonus into. Required. */
    private String payoutYearMonth;
}