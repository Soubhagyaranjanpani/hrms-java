package com.hrms.fnf.application;

import com.hrms.payroll.application.SalaryConfigService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Pure calculation - no DB access beyond reading config, so the gratuity/leave-
 * encashment math is independently testable.
 *
 * Gratuity mirrors the Payment of Gratuity Act, 1972 formula: (15 x last drawn
 * basic+DA x years of service) / 26, for >= 5 years of continuous service. Both
 * "15" and "26" are configurable (fnf.gratuity.days.per.year, fnf.gratuity.divisor)
 * rather than hardcoded - confirm current figures and the eligibility threshold
 * with finance/compliance before relying on this for statutory compliance, the
 * same caveat as BonusEligibilityCalculator's statutory figures.
 */
@Component
@RequiredArgsConstructor
public class FnfCalculator {

    private static final double DEFAULT_GRATUITY_DAYS_PER_YEAR = 15.0;
    private static final double DEFAULT_GRATUITY_DIVISOR = 26.0;
    private static final double DEFAULT_GRATUITY_MIN_YEARS = 5.0;
    private static final double DEFAULT_LEAVE_ENCASHMENT_DIVISOR = 30.0; // days per month

    private final SalaryConfigService configService;

    public record Result(boolean gratuityEligible, double gratuityAmount, double leaveEncashmentAmount) {}

    public Result calculate(double lastDrawnBasicPlusDa, double yearsOfService, double leaveBalanceDays) {
        double minYears = configOrDefault("fnf.gratuity.min.years", DEFAULT_GRATUITY_MIN_YEARS);
        boolean eligible = yearsOfService >= minYears;

        double gratuityAmount = 0.0;
        if (eligible) {
            double daysPerYear = configOrDefault("fnf.gratuity.days.per.year", DEFAULT_GRATUITY_DAYS_PER_YEAR);
            double divisor = configOrDefault("fnf.gratuity.divisor", DEFAULT_GRATUITY_DIVISOR);
            gratuityAmount = (daysPerYear * lastDrawnBasicPlusDa * yearsOfService) / divisor;
        }

        double encashmentDivisor = configOrDefault("fnf.leave.encashment.divisor", DEFAULT_LEAVE_ENCASHMENT_DIVISOR);
        double perDayRate = lastDrawnBasicPlusDa / encashmentDivisor;
        double leaveEncashmentAmount = perDayRate * leaveBalanceDays;

        return new Result(eligible, round2(gratuityAmount), round2(leaveEncashmentAmount));
    }

    private double configOrDefault(String key, double fallback) {
        Double value = configService.getValue(key);
        return value != null ? value : fallback;
    }

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
