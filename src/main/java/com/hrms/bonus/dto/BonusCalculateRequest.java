package com.hrms.bonus.dto;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class BonusCalculateRequest {

    private String financialYear;   // required, e.g. "2025-26"

    private Long employeeId;        // optional — omit to calculate for every employee
    // who has at least one payroll record in that year

    private Double bonusPercent;    // optional — omit to use the configured statutory minimum
}