package com.hrms.bonus.domain;

public enum BonusStatus {
    CALCULATED,     // freshly computed, awaiting HR/Admin approval
    NOT_ELIGIBLE,   // average monthly wage exceeded the statutory eligibility ceiling
    APPROVED,
    REJECTED,
    PAID            // reflected into a PayrollRecord's bonusAmount
}