package com.hrms.attendance.application;

import com.hrms.attendance.domain.Attendance;
import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.attendance.domain.AttendanceStatus;
import com.hrms.attendance.engine.AttendancePolicyEngine;
import com.hrms.attendance.infrastructure.AttendanceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class CloseAttendanceDayUseCase {

    private final AttendanceRepository attendanceRepo;
    private final AttendancePolicyService policyService;
    private final ShiftPolicyService shiftPolicyService;
    private final AttendancePolicyEngine policyEngine;
    private final PlatformTransactionManager transactionManager;

    public void execute() {
        log.info("CloseAttendanceDayUseCase started");

        LocalDateTime nowDt = currentDateTime();
        LocalDate today = nowDt.toLocalDate();

        AttendancePolicy policy = policyService.findActiveOptional().orElse(null);
        if (policy == null) {
            log.warn("No active attendance policy found");
            return;
        }

        ShiftPolicyService.ResolvedShift shift = shiftPolicyService.resolveEffectiveShift(null, policy);
        AttendancePolicyEngine.EffectiveRules rules = policyEngine.resolveEffectiveRules(policy, shift);
        if (rules.shiftEnd() == null) {
            log.warn("No shiftEnd configured for active policy/shift");
            return;
        }

        int closedYesterday = closeOpenRecordsForDate(today.minusDays(1), rules, nowDt, true);
        int closedToday = 0;
        if (!rules.nightShift()) {
            closedToday = closeOpenRecordsForDate(today, rules, nowDt, false);
        }

        log.info("CloseAttendanceDayUseCase completed (closedYesterday={}, closedToday={})",
                closedYesterday, closedToday);
    }

    private int closeOpenRecordsForDate(
            LocalDate date,
            AttendancePolicyEngine.EffectiveRules rules,
            LocalDateTime nowDt,
            boolean overnightPass) {
        LocalDateTime shiftEndDt = (overnightPass || rules.nightShift() || !rules.shiftEnd().isAfter(rules.shiftStart()))
                ? LocalDateTime.of(date.plusDays(1), rules.shiftEnd())
                : LocalDateTime.of(date, rules.shiftEnd());

        if (nowDt.isBefore(shiftEndDt)) {
            return 0;
        }

        List<Attendance> attendances = attendanceRepo.findOpenAttendancesByDate(date);
        int closedCount = 0;

        for (Attendance att : attendances) {
            if (att == null || att.getId() == null) {
                continue;
            }
            try {
                boolean closed = runInNewTransaction(() ->
                        closeSingleRecord(att.getId(), rules, nowDt, overnightPass));
                if (closed) {
                    closedCount++;
                }
            } catch (Exception ex) {
                log.error("Failed to close attendance id={}: {}", att.getId(), ex.getMessage());
            }
        }
        return closedCount;
    }

    private boolean closeSingleRecord(
            Long attendanceId,
            AttendancePolicyEngine.EffectiveRules rules,
            LocalDateTime nowDt,
            boolean overnightPass) {
        Optional<Attendance> lockedOpt = attendanceRepo.findByIdForUpdate(attendanceId);
        if (lockedOpt.isEmpty()) {
            return false;
        }
        Attendance att = lockedOpt.get();
        if (Boolean.TRUE.equals(att.getIsDeleted()) || att.getCheckIn() == null || att.getCheckOut() != null) {
            return false;
        }
        if (att.getStatus() == AttendanceStatus.LEAVE || att.getStatus() == AttendanceStatus.HOLIDAY) {
            return false;
        }

        // Missing-checkout policy: do not fabricate checkout timestamps or synthetic working hours.
        // Preserve checkIn intact with checkOut=null so open records remain flagged for manual/HR review.
        log.info("Detected open attendance id={} (employeeId={}, date={}, checkIn={}) past shift end; leaving unclosed without fabricating checkOut",
                att.getId(),
                att.getEmployee() != null ? att.getEmployee().getId() : null,
                att.getDate(),
                att.getCheckIn());
        return false;
    }

    private boolean runInNewTransaction(java.util.function.BooleanSupplier action) {
        if (transactionManager == null) {
            return action.getAsBoolean();
        }
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        Boolean result = template.execute(status -> action.getAsBoolean());
        return Boolean.TRUE.equals(result);
    }

    protected LocalDateTime currentDateTime() {
        return LocalDateTime.now();
    }
}