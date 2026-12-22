package com.hrms.arrear.application;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.time.YearMonth;
import java.time.format.DateTimeFormatter;

/** Pure calculation — no DB access — so the month-counting logic is independently testable. */
@Component
public class ArrearCalculator {

    private static final DateTimeFormatter YM = DateTimeFormatter.ofPattern("yyyy-MM");

    public record Result(int monthsCount, double arrearAmount) {}

    public Result calculate(String fromYearMonth, String toYearMonth, double monthlyDifference) {
        YearMonth from = parse(fromYearMonth, "fromYearMonth");
        YearMonth to = parse(toYearMonth, "throughYearMonth");

        if (to.isBefore(from)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "throughYearMonth (" + toYearMonth + ") is before the revision's effective month (" + fromYearMonth + ")");
        }

        int months = (int) (from.until(to, java.time.temporal.ChronoUnit.MONTHS)) + 1;
        double amount = monthlyDifference * months;
        return new Result(months, amount);
    }

    private YearMonth parse(String value, String fieldName) {
        try {
            return YearMonth.parse(value, YM);
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, fieldName + " must look like \"2026-04\"");
        }
    }
}