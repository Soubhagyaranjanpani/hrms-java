package com.hrms.bonus.application;

import com.hrms.payroll.domain.PayrollRecord;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Pure calculation — no DB access, no Spring annotations beyond @Component so it
 * can be injected, which makes it trivially unit-testable in isolation.
 *
 * Mirrors the shape of the Payment of Bonus Act, 1965 (confirm current threshold
 * values with finance/compliance — they're injected as config, not hardcoded here):
 *   - eligibility: average monthly (basic + DA) must be <= the eligibility ceiling
 *   - calculation: each month's (basic + DA) is capped at the (lower) calculation
 *     ceiling before being summed and multiplied by the bonus percentage
 */
@Component
public class BonusEligibilityCalculator {

    public record Result(
            boolean eligible,
            double averageMonthlyWage,
            double calculationBase,
            int monthsConsidered,
            double appliedPercent,
            double bonusAmount
    ) {}

    public Result calculate(
            List<PayrollRecord> recordsInYear,
            double requestedPercent,
            double statutoryMinPercent,
            double statutoryMaxPercent,
            double eligibilityWageCeiling,
            double calculationWageCeiling) {

        if (recordsInYear.isEmpty()) {
            return new Result(false, 0, 0, 0, 0, 0);
        }

        double totalActualWage = 0;
        double totalCappedWage = 0;
        for (PayrollRecord r : recordsInYear) {
            double monthlyWage = safe(r.getBasicSalary()) + safe(r.getDearnessAllowance());
            totalActualWage += monthlyWage;
            totalCappedWage += Math.min(monthlyWage, calculationWageCeiling);
        }

        int months = recordsInYear.size();
        double averageMonthlyWage = totalActualWage / months;

        boolean eligible = averageMonthlyWage <= eligibilityWageCeiling;
        if (!eligible) {
            return new Result(false, averageMonthlyWage, totalCappedWage, months, 0, 0);
        }

        double appliedPercent = clamp(
                requestedPercent > 0 ? requestedPercent : statutoryMinPercent,
                statutoryMinPercent,
                statutoryMaxPercent
        );

        double bonusAmount = totalCappedWage * (appliedPercent / 100.0);

        return new Result(true, averageMonthlyWage, totalCappedWage, months, appliedPercent, bonusAmount);
    }

    private double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private double safe(Double v) {
        return v != null ? v : 0.0;
    }
}