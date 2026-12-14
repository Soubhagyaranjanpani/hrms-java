package com.hrms.attendance.application;

import com.hrms.attendance.domain.Attendance;
import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.attendance.domain.AttendanceStatus;
import com.hrms.attendance.engine.AttendancePolicyEngine;
import com.hrms.attendance.infrastructure.AttendanceRepository;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.Holiday;
import com.hrms.leave.domain.Leave;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
public class MarkAbsentUseCase {

    private final EmployeeRepository employeeRepo;
    private final AttendanceRepository attendanceRepo;
    private final AttendancePolicyService policyService;
    private final ShiftPolicyService shiftPolicyService;
    private final AttendancePolicyEngine policyEngine;
    private final AttendanceCalendarSupport calendarSupport;
    private final PlatformTransactionManager transactionManager;

    public void execute() {
        log.info("MarkAbsentUseCase started");

        LocalDateTime nowDt = currentDateTime();
        LocalDate today = nowDt.toLocalDate();

        AttendancePolicy activePolicy = policyService.findActiveOptional().orElse(null);
        boolean rotationalPolicy = activePolicy != null
                && activePolicy.getWeeklyOffPolicy() != null
                && "ROTATIONAL".equalsIgnoreCase(activePolicy.getWeeklyOffPolicy().trim());
        if (!rotationalPolicy && calendarSupport.isWeeklyOff(today, activePolicy)) {
            log.info("MarkAbsentUseCase skipped: {} is configured as weekly off", today);
            return;
        }

        ShiftPolicyService.ResolvedShift shift = shiftPolicyService.resolveEffectiveShift(null, activePolicy);
        AttendancePolicyEngine.EffectiveRules rules = policyEngine.resolveEffectiveRules(activePolicy, shift);
        if (!hasCheckInCutoffPassed(nowDt, today, rules)) {
            log.info("MarkAbsentUseCase skipped: check-in window/cutoff for shift {} has not closed yet", rules.shiftCode());
            return;
        }

        List<Employee> employees = employeeRepo.findByIsActiveTrueAndIsDeletedFalse();
        if (employees == null || employees.isEmpty()) {
            log.info("MarkAbsentUseCase completed (no active employees)");
            return;
        }

        Set<Long> existingEmployeeIds = new HashSet<>(attendanceRepo.findEmployeeIdsWithAttendanceOnDate(today));
        List<Holiday> todayHolidays = calendarSupport.fetchActiveHolidays(today, today);
        Map<Long, List<Leave>> approvedLeavesByEmp = calendarSupport.getAllApprovedLeavesCoveringDate(today);
        Set<Long> approvedClientSiteEmpIds = calendarSupport.resolveEmployeeIdsWithApprovedClientSiteOnDate(today);

        int markedCount = 0;
        int failureCount = 0;

        for (Employee emp : employees) {
            if (emp == null || emp.getId() == null) {
                continue;
            }
            if (Boolean.TRUE.equals(emp.getIsRetirement())) {
                continue;
            }
            if (emp.getJoiningDate() != null && emp.getJoiningDate().isAfter(today)) {
                continue;
            }
            if (existingEmployeeIds.contains(emp.getId())) {
                continue;
            }
            if (calendarSupport.isWeeklyOff(today, activePolicy, emp)) {
                continue;
            }
            if (calendarSupport.isHolidayForEmployee(emp, today, todayHolidays)) {
                continue;
            }
            if (approvedLeavesByEmp.containsKey(emp.getId())) {
                continue;
            }
            if (approvedClientSiteEmpIds.contains(emp.getId())) {
                continue;
            }

            try {
                boolean marked = runInNewTransaction(() -> markSingleEmployeeAbsent(emp, today));
                if (marked) {
                    markedCount++;
                }
                existingEmployeeIds.add(emp.getId());
            } catch (DataIntegrityViolationException ex) {
                log.info("Skipped marking absent for employee id={} due to concurrent attendance record", emp.getId());
                existingEmployeeIds.add(emp.getId());
            } catch (Exception ex) {
                failureCount++;
                log.error("Failed to mark absent for employee id={}: {}", emp.getId(), ex.getMessage());
            }
        }

        log.info("MarkAbsentUseCase completed (markedAbsent={}, failures={})", markedCount, failureCount);
    }

    private boolean markSingleEmployeeAbsent(Employee emp, LocalDate today) {
        attendanceRepo.lockEmployeeById(emp.getId());
        Optional<Attendance> lockedExisting = attendanceRepo.findByEmployeeAndDateForUpdate(emp, today);
        if (lockedExisting.isPresent() && !Boolean.TRUE.equals(lockedExisting.get().getIsDeleted())) {
            return false;
        }

        Attendance att = lockedExisting.orElseGet(Attendance::new);
        att.setEmployee(emp);
        att.setDate(today);
        att.setStatus(AttendanceStatus.ABSENT);
        att.setIsLate(false);
        att.setIsEarlyExit(false);
        att.setIsDeleted(false);
        if (att.getId() == null) {
            att.setCreatedBy("SYSTEM");
        } else {
            att.setUpdatedBy("SYSTEM");
        }
        attendanceRepo.saveAndFlush(att);
        return true;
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

    private boolean hasCheckInCutoffPassed(
            LocalDateTime nowDt,
            LocalDate today,
            AttendancePolicyEngine.EffectiveRules rules) {
        LocalDateTime shiftStartDt = LocalDateTime.of(today, rules.shiftStart());
        LocalDateTime shiftEndDt = (rules.nightShift() || !rules.shiftEnd().isAfter(rules.shiftStart()))
                ? LocalDateTime.of(today.plusDays(1), rules.shiftEnd())
                : LocalDateTime.of(today, rules.shiftEnd());

        LocalDateTime cutoff;
        if (rules.checkInCloseMinutes() >= 0) {
            cutoff = shiftStartDt.plusMinutes(rules.checkInCloseMinutes());
        } else {
            long halfDayMins = Math.max(60L, Math.round(rules.halfDayThresholdHours() * 60.0));
            LocalDateTime halfDayCutoff = shiftStartDt.plusMinutes(halfDayMins);
            cutoff = halfDayCutoff.isBefore(shiftEndDt) ? halfDayCutoff : shiftEndDt;
        }
        return !nowDt.isBefore(cutoff);
    }

    protected LocalDateTime currentDateTime() {
        return LocalDateTime.now();
    }
}
