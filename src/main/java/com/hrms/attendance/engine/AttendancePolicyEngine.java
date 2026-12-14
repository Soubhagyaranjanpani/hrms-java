package com.hrms.attendance.engine;

import com.hrms.attendance.application.ShiftPolicyService;
import com.hrms.attendance.domain.Attendance;
import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.attendance.domain.AttendanceStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

@Component
public class AttendancePolicyEngine {

    private static final double DEFAULT_HALF_DAY_HOURS = 4.0;
    private static final double DEFAULT_FULL_DAY_HOURS = 8.0;
    private static final int DEFAULT_GRACE_MINUTES = 15;
    public static final int REQUIRED_CHECK_IN_BEFORE_MINUTES = 60;
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    @Value("${attendance.punch.check-in-close-minutes:-1}")
    private int configuredCheckInCloseMinutes = -1;

    public record EffectiveRules(
            String shiftCode,
            String shiftName,
            LocalTime shiftStart,
            LocalTime shiftEnd,
            double shiftDurationHours,
            double halfDayThresholdHours,
            double fullDayHours,
            int graceMinutes,
            int breakMinutes,
            int checkInBeforeMinutes,
            int checkInCloseMinutes,
            boolean enforceCheckOutAfterShift,
            int checkOutGraceMinutes,
            boolean allowOvertime,
            boolean nightShift
    ) {
    }

    public record PunchWindowDecision(
            boolean allowed,
            String message,
            LocalDate attendanceDate,
            LocalDateTime shiftStartDateTime,
            LocalDateTime shiftEndDateTime
    ) {
    }

    public EffectiveRules resolveEffectiveRules(
            AttendancePolicy policy,
            ShiftPolicyService.ResolvedShift shift) {
        LocalTime shiftStart = (shift != null && shift.startTime() != null)
                ? shift.startTime()
                : (policy != null && policy.getShiftStart() != null ? policy.getShiftStart() : LocalTime.of(9, 0));
        LocalTime shiftEnd = (shift != null && shift.endTime() != null)
                ? shift.endTime()
                : (policy != null && policy.getShiftEnd() != null ? policy.getShiftEnd() : LocalTime.of(18, 0));

        boolean nightShift = (shift != null && shift.nightShift())
                || (policy != null && Boolean.TRUE.equals(policy.getIsNightShift()))
                || shiftEnd.isBefore(shiftStart);

        long shiftMinutes = calculateShiftDurationMinutes(shiftStart, shiftEnd, nightShift);
        double shiftDurationHours = shift != null && shift.durationHours() > 0
                ? shift.durationHours()
                : Math.round((shiftMinutes / 60.0) * 100.0) / 100.0;

        int breakMinutes = shift != null
                ? Math.max(0, shift.breakMinutes())
                : (policy != null && policy.getBreakMinutes() != null ? Math.max(0, policy.getBreakMinutes()) : 0);

        int graceMinutes = shift != null
                ? Math.max(0, shift.graceMinutes())
                : (policy != null && policy.getGraceMinutes() != null ? Math.max(0, policy.getGraceMinutes()) : DEFAULT_GRACE_MINUTES);

        double netShiftHours = Math.max(1.0, (shiftMinutes - Math.min(shiftMinutes, breakMinutes)) / 60.0);

        double effectiveFullDay;
        if (policy != null && policy.getFullDayHours() != null && policy.getFullDayHours() > 0) {
            effectiveFullDay = policy.getFullDayHours().doubleValue();
        } else {
            effectiveFullDay = shift != null ? Math.round(netShiftHours * 100.0) / 100.0 : DEFAULT_FULL_DAY_HOURS;
        }

        double policyHalfDay = (policy != null && policy.getHalfDayThresholdHours() != null && policy.getHalfDayThresholdHours() >= 0)
                ? policy.getHalfDayThresholdHours().doubleValue()
                : DEFAULT_HALF_DAY_HOURS;
        double effectiveHalfDay = Math.min(policyHalfDay, effectiveFullDay);

        int checkInBeforeMinutes = (policy != null && policy.getCheckInBeforeMinutes() != null && policy.getCheckInBeforeMinutes() >= 0)
                ? policy.getCheckInBeforeMinutes()
                : REQUIRED_CHECK_IN_BEFORE_MINUTES;

        boolean enforceCheckOut = policy != null && Boolean.TRUE.equals(policy.getEnforceCheckOutAfterShift());

        int checkOutGraceMinutes = (policy != null && policy.getCheckOutGraceMinutes() != null)
                ? Math.max(0, policy.getCheckOutGraceMinutes())
                : graceMinutes;

        boolean allowOvertime = policy != null && Boolean.TRUE.equals(policy.getAllowOvertime());

        String shiftCode = shift != null ? shift.code()
                : (policy != null && policy.getShiftCode() != null ? policy.getShiftCode() : "GS");
        String shiftName = shift != null ? shift.name()
                : (policy != null && policy.getName() != null ? policy.getName() : "General Shift");

        return new EffectiveRules(
                shiftCode,
                shiftName,
                shiftStart,
                shiftEnd,
                shiftDurationHours,
                effectiveHalfDay,
                effectiveFullDay,
                graceMinutes,
                breakMinutes,
                checkInBeforeMinutes,
                configuredCheckInCloseMinutes,
                enforceCheckOut,
                checkOutGraceMinutes,
                allowOvertime,
                nightShift
        );
    }

    public PunchWindowDecision validateCheckInWindow(LocalDateTime now, EffectiveRules rules) {
        LocalDate today = now.toLocalDate();
        LocalTime nowTime = now.toLocalTime();
        LocalTime start = rules.shiftStart();
        LocalTime end = rules.shiftEnd();

        LocalDate attendanceDate = today;
        LocalDateTime shiftStartDt = LocalDateTime.of(today, start);
        LocalDateTime shiftEndDt = rules.nightShift() || !end.isAfter(start)
                ? LocalDateTime.of(today.plusDays(1), end)
                : LocalDateTime.of(today, end);

        if (rules.nightShift()) {
            if (start.isBefore(LocalTime.of(4, 0)) && nowTime.isAfter(LocalTime.of(20, 0))) {
                attendanceDate = today;
                shiftStartDt = LocalDateTime.of(today.plusDays(1), start);
                shiftEndDt = LocalDateTime.of(today.plusDays(1), end);
            } else if (!nowTime.isAfter(end) && start.isAfter(end)) {
                attendanceDate = today.minusDays(1);
                shiftStartDt = LocalDateTime.of(attendanceDate, start);
                shiftEndDt = LocalDateTime.of(today, end);
            }
        } else if (start.isBefore(LocalTime.of(0, 0).plusMinutes(rules.checkInBeforeMinutes()))
                && nowTime.isAfter(LocalTime.of(22, 0))) {
            // Shift starts shortly after midnight (e.g. 00:30), so opening window falls late prev evening
            attendanceDate = today.plusDays(1);
            shiftStartDt = LocalDateTime.of(attendanceDate, start);
            shiftEndDt = LocalDateTime.of(attendanceDate, end);
        }

        LocalDateTime openDt = shiftStartDt.minusMinutes(rules.checkInBeforeMinutes());
        if (now.isBefore(openDt)) {
            long remainingMins = Duration.between(now, openDt).toMinutes() + 1;
            String allowedStr = openDt.toLocalTime().format(HH_MM);
            return new PunchWindowDecision(
                    false,
                    "Check-in opens " + rules.checkInBeforeMinutes() + " minutes before your shift start at "
                            + allowedStr + " (" + remainingMins + " min remaining). Early check-in is not permitted.",
                    attendanceDate,
                    shiftStartDt,
                    shiftEndDt
            );
        }

        LocalDateTime closeDt = rules.checkInCloseMinutes() >= 0
                ? shiftStartDt.plusMinutes(rules.checkInCloseMinutes())
                : shiftEndDt;

        if (now.isAfter(closeDt)) {
            String closeStr = closeDt.toLocalTime().format(HH_MM);
            return new PunchWindowDecision(
                    false,
                    "Check-in window closed at " + closeStr + " for " + rules.shiftName() + ".",
                    attendanceDate,
                    shiftStartDt,
                    shiftEndDt
            );
        }

        return new PunchWindowDecision(true, "OK", attendanceDate, shiftStartDt, shiftEndDt);
    }

    public PunchWindowDecision validateCheckOutWindow(
            LocalDateTime now,
            LocalDate attendanceDate,
            LocalTime checkInTime,
            EffectiveRules rules) {
        if (checkInTime == null) {
            return new PunchWindowDecision(false, "Check-in missing", attendanceDate, null, null);
        }

        LocalDateTime checkInDt = resolveCheckInDateTime(attendanceDate, checkInTime, rules);
        LocalDateTime[] shiftBounds = resolveShiftWindowBounds(attendanceDate, rules);
        LocalDateTime shiftStartDt = shiftBounds[0];
        LocalDateTime shiftEndDt = shiftBounds[1];

        if (now.isBefore(checkInDt)) {
            return new PunchWindowDecision(
                    false,
                    "Checkout time cannot be earlier than check-in time",
                    attendanceDate,
                    shiftStartDt,
                    shiftEndDt
            );
        }

        if (rules.enforceCheckOutAfterShift() && shiftEndDt != null) {
            LocalDateTime allowedOutFrom = shiftEndDt.minusMinutes(Math.max(0, rules.checkOutGraceMinutes()));
            if (now.isBefore(allowedOutFrom)) {
                return new PunchWindowDecision(
                        false,
                        "Check-out is enforced after shift end (" + allowedOutFrom.toLocalTime().format(HH_MM) + "). Early checkout is not permitted.",
                        attendanceDate,
                        shiftStartDt,
                        shiftEndDt
                );
            }
        }

        // Checkout permitted once checked in when shift-end lock is disabled or window has opened
        return new PunchWindowDecision(true, "OK", attendanceDate, shiftStartDt, shiftEndDt);
    }

    public void applyCheckIn(Attendance att, EffectiveRules rules) {
        if (att == null || rules == null) {
            return;
        }
        LocalTime checkInTime = att.getCheckIn();
        if (checkInTime == null) {
            att.setStatus(AttendanceStatus.ABSENT);
            att.setIsLate(false);
            att.setIsEarlyExit(false);
            return;
        }

        LocalDate attDate = att.getDate() != null ? att.getDate() : LocalDate.now();
        LocalDateTime checkInDt = resolveCheckInDateTime(attDate, checkInTime, rules);
        LocalDateTime shiftStartDt = resolveShiftWindowBounds(attDate, rules)[0];

        boolean isLate = isLateArrival(checkInDt, shiftStartDt, rules.graceMinutes());
        att.setIsLate(isLate);
        if (att.getIsEarlyExit() == null) {
            att.setIsEarlyExit(false);
        }

        if (!isLate) {
            att.setStatus(AttendanceStatus.PRESENT);
            return;
        }

        long halfDayMinutes = Math.round(rules.halfDayThresholdHours() * 60.0);
        long minsLate = Math.max(0L, Duration.between(shiftStartDt, checkInDt).toMinutes());

        if (minsLate >= halfDayMinutes) {
            att.setStatus(AttendanceStatus.HALF_DAY);
        } else {
            att.setStatus(AttendanceStatus.PRESENT);
        }
    }

    public void applyCheckOut(Attendance att, EffectiveRules rules) {
        applyCheckOut(att, rules, null);
    }

    public void applyCheckOut(Attendance att, EffectiveRules rules, LocalDateTime explicitCheckOutDt) {
        if (att == null || rules == null || att.getCheckIn() == null || att.getCheckOut() == null) {
            return;
        }

        LocalDate attDate = att.getDate() != null ? att.getDate() : LocalDate.now();
        LocalDateTime[] shiftBounds = resolveShiftWindowBounds(attDate, rules);
        LocalDateTime shiftStartDt = shiftBounds[0];
        LocalDateTime shiftEndDt = shiftBounds[1];

        LocalDateTime checkInDt = resolveCheckInDateTime(attDate, att.getCheckIn(), rules);
        LocalDateTime checkOutDt = explicitCheckOutDt != null
                ? explicitCheckOutDt
                : resolveCheckOutDateTime(checkInDt, att.getCheckOut(), rules);

        // Mandatory Duty Hours Rule: Effective Duty Start = max(Actual Check-In, Assigned Shift Start)
        LocalDateTime effectiveDutyStart = checkInDt.isAfter(shiftStartDt) ? checkInDt : shiftStartDt;

        // If checkout happens before scheduled shift starts (or checkIn), working hours = 0.0 (never negative)
        long effectiveSeconds = (checkOutDt.isAfter(effectiveDutyStart) && !checkOutDt.isBefore(checkInDt))
                ? Duration.between(effectiveDutyStart, checkOutDt).getSeconds()
                : 0L;

        double storedHours = Math.round((effectiveSeconds / 3600.0) * 100.0) / 100.0;
        att.setWorkingHours(storedHours);

        // Threshold comparisons run BEFORE rounding using exact seconds so boundary values are never rounded into a higher band
        long halfDaySeconds = Math.round(rules.halfDayThresholdHours() * 3600.0);
        long fullDaySeconds = Math.round(rules.fullDayHours() * 3600.0);

        if (effectiveSeconds < halfDaySeconds) {
            att.setStatus(AttendanceStatus.ABSENT);
        } else if (effectiveSeconds < fullDaySeconds) {
            att.setStatus(AttendanceStatus.HALF_DAY);
        } else {
            att.setStatus(AttendanceStatus.PRESENT);
        }

        double overtimeHours = 0.0;
        if (rules.allowOvertime() && effectiveSeconds > fullDaySeconds) {
            long overtimeSeconds = effectiveSeconds - fullDaySeconds;
            overtimeHours = Math.round((overtimeSeconds / 3600.0) * 100.0) / 100.0;
        }
        att.setOvertimeHours(overtimeHours);

        if (rules.shiftStart() != null) {
            att.setIsLate(isLateArrival(checkInDt, shiftStartDt, rules.graceMinutes()));
        } else if (att.getIsLate() == null) {
            att.setIsLate(false);
        }

        if (rules.shiftEnd() != null) {
            att.setIsEarlyExit(checkOutDt.isBefore(shiftEndDt));
        } else if (att.getIsEarlyExit() == null) {
            att.setIsEarlyExit(false);
        }
    }

    private LocalDateTime[] resolveShiftWindowBounds(LocalDate attendanceDate, EffectiveRules rules) {
        LocalTime start = rules.shiftStart() != null ? rules.shiftStart() : LocalTime.of(9, 0);
        LocalTime end = rules.shiftEnd() != null ? rules.shiftEnd() : LocalTime.of(18, 0);
        LocalDateTime shiftStartDt = LocalDateTime.of(attendanceDate, start);
        LocalDateTime shiftEndDt = (rules.nightShift() || !end.isAfter(start))
                ? LocalDateTime.of(attendanceDate.plusDays(1), end)
                : LocalDateTime.of(attendanceDate, end);

        if (rules.nightShift() && start.isBefore(LocalTime.of(4, 0)) && !end.isBefore(start)) {
            shiftStartDt = LocalDateTime.of(attendanceDate.plusDays(1), start);
            shiftEndDt = LocalDateTime.of(attendanceDate.plusDays(1), end);
        }
        return new LocalDateTime[]{shiftStartDt, shiftEndDt};
    }

    private LocalDateTime resolveCheckInDateTime(LocalDate attendanceDate, LocalTime checkInTime, EffectiveRules rules) {
        LocalDateTime shiftStartDt = resolveShiftWindowBounds(attendanceDate, rules)[0];
        LocalTime start = rules.shiftStart() != null ? rules.shiftStart() : LocalTime.of(9, 0);
        LocalTime end = rules.shiftEnd() != null ? rules.shiftEnd() : LocalTime.of(18, 0);

        if (rules.nightShift() && start.isAfter(end) && !checkInTime.isAfter(end)) {
            // Checked in after midnight (e.g. 00:30 for 22:00-06:00 night shift)
            return LocalDateTime.of(attendanceDate.plusDays(1), checkInTime);
        }
        if (rules.nightShift() && start.isBefore(LocalTime.of(4, 0)) && checkInTime.isAfter(LocalTime.of(20, 0))) {
            // Checked in before midnight on previous date (e.g. 23:30 for 00:30 shift anchored to next day)
            return LocalDateTime.of(attendanceDate, checkInTime);
        }
        if (shiftStartDt.toLocalDate().equals(attendanceDate)
                && start.isBefore(LocalTime.of(2, 0))
                && checkInTime.isAfter(LocalTime.of(22, 0))) {
            return LocalDateTime.of(attendanceDate.minusDays(1), checkInTime);
        }
        return LocalDateTime.of(attendanceDate, checkInTime);
    }

    private LocalDateTime resolveCheckOutDateTime(LocalDateTime checkInDt, LocalTime checkOutTime, EffectiveRules rules) {
        LocalDate checkInDate = checkInDt.toLocalDate();
        LocalDateTime candidate = LocalDateTime.of(checkInDate, checkOutTime);
        if (rules.nightShift() && candidate.isBefore(checkInDt)) {
            return LocalDateTime.of(checkInDate.plusDays(1), checkOutTime);
        }
        return candidate;
    }

    public void applyPolicy(Attendance att, AttendancePolicy policy) {
        if (att == null || policy == null || att.getCheckIn() == null || att.getCheckOut() == null) {
            return;
        }
        EffectiveRules rules = resolveEffectiveRules(policy, null);
        applyCheckOut(att, rules);
    }

    public long calculateShiftDurationMinutes(LocalTime start, LocalTime end, boolean isOvernight) {
        if (start == null || end == null) {
            return 8L * 60L;
        }
        long mins = Duration.between(start, end).toMinutes();
        if (mins <= 0 || isOvernight) {
            if (mins <= 0) {
                mins += 24L * 60L;
            }
        }
        return mins;
    }

    public long calculateWorkingMinutes(LocalTime checkIn, LocalTime checkOut, boolean isOvernight) {
        if (checkIn == null || checkOut == null) {
            return 0L;
        }
        long rawMinutes = Duration.between(checkIn, checkOut).toMinutes();
        if (rawMinutes < 0) {
            if (isOvernight) {
                rawMinutes += 24L * 60L;
            } else {
                rawMinutes = 0L;
            }
        }
        return rawMinutes;
    }

    public double calculateNetWorkingHours(long rawMinutes, int breakMinutes, double halfDayThresholdHours) {
        long netMinutes = Math.max(0L, rawMinutes);
        if (breakMinutes > 0 && netMinutes > breakMinutes) {
            long halfDayMinutes = Math.round(halfDayThresholdHours * 60.0);
            if (netMinutes >= halfDayMinutes + breakMinutes) {
                netMinutes -= breakMinutes;
            }
        }
        return Math.max(0.0, Math.round((netMinutes / 60.0) * 100.0) / 100.0);
    }

    public double calculateOvertimeHours(double netHours, double fullDayHours, boolean allowOvertime) {
        if (allowOvertime && netHours > fullDayHours) {
            return Math.round((netHours - fullDayHours) * 100.0) / 100.0;
        }
        return 0.0;
    }

    public boolean isLateArrival(LocalDateTime checkInDt, LocalDateTime shiftStartDt, int graceMinutes) {
        if (checkInDt == null || shiftStartDt == null) {
            return false;
        }
        return checkInDt.isAfter(shiftStartDt.plusMinutes(Math.max(0, graceMinutes)));
    }

    public long calculateMinutesAfterShiftStart(LocalDate attDate, LocalTime checkInTime, EffectiveRules rules) {
        if (checkInTime == null || rules == null) {
            return 0L;
        }
        LocalDate effectiveDate = attDate != null ? attDate : LocalDate.now();
        LocalDateTime checkInDt = resolveCheckInDateTime(effectiveDate, checkInTime, rules);
        LocalDateTime shiftStartDt = resolveShiftWindowBounds(effectiveDate, rules)[0];
        return Math.max(0L, Duration.between(shiftStartDt, checkInDt).toMinutes());
    }

    public boolean isLateArrival(LocalTime checkIn, LocalTime shiftStart, int graceMinutes, boolean isOvernight) {
        if (checkIn == null || shiftStart == null) {
            return false;
        }
        LocalTime graceEnd = shiftStart.plusMinutes(Math.max(0, graceMinutes));
        if (!isOvernight) {
            return checkIn.isAfter(graceEnd);
        }
        if (shiftStart.isBefore(LocalTime.of(4, 0)) && checkIn.isAfter(LocalTime.of(20, 0))) {
            return false;
        }
        if (graceEnd.isBefore(shiftStart)) {
            return !checkIn.isAfter(shiftStart.minusHours(4)) && checkIn.isAfter(graceEnd);
        }
        return checkIn.isAfter(graceEnd) && checkIn.isAfter(shiftStart.minusHours(4));
    }

    public boolean isEarlyExit(LocalTime checkOut, LocalTime shiftStart, LocalTime shiftEnd, boolean isOvernight) {
        if (checkOut == null || shiftEnd == null) {
            return false;
        }
        if (!isOvernight) {
            return checkOut.isBefore(shiftEnd);
        }
        if (shiftStart != null) {
            return checkOut.isAfter(shiftStart) || checkOut.isBefore(shiftEnd);
        }
        return checkOut.isBefore(shiftEnd);
    }
}
