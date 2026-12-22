package com.hrms.attendance.application;

import com.hrms.attendance.domain.Attendance;
import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.attendance.domain.AttendanceStatus;
import com.hrms.attendance.dto.AllEmployeeAttendanceResponse;
import com.hrms.attendance.engine.AttendancePolicyEngine;
import com.hrms.attendance.infrastructure.AttendancePolicyRepository;
import com.hrms.attendance.infrastructure.AttendanceRepository;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.application.LeaveScopeHelper;
import com.hrms.leave.domain.Holiday;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.infrastructure.LeaveRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class GetAllEmployeeAttendanceUseCase {

    private final AttendanceRepository attendanceRepo;
    private final EmployeeRepository empRepo;
    private final AttendancePolicyRepository policyRepo;
    private final LeaveRepository leaveRepo;
    private final AttendanceCalendarSupport calendarSupport;
    private final AttendancePolicyEngine policyEngine;
    private final LeaveScopeHelper scopeHelper;

    @Transactional(readOnly = true)
    public List<AllEmployeeAttendanceResponse> execute(
            String email,
            LocalDate date,
            LocalDate startDate,
            LocalDate endDate,
            Long departmentId,
            Long branchId,
            String status,
            String search) {

        if (email == null || email.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication is required");
        }
        Employee viewer = empRepo.findByEmail(email)
                .filter(e -> !Boolean.TRUE.equals(e.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Employee not found"));

        LocalDate rangeStart;
        LocalDate rangeEnd;
        if (startDate != null || endDate != null) {
            rangeStart = startDate != null ? startDate : endDate;
            rangeEnd = endDate != null ? endDate : startDate;
        } else if (date != null) {
            rangeStart = date;
            rangeEnd = date;
        } else {
            LocalDate today = LocalDate.now();
            rangeStart = today;
            rangeEnd = today;
        }

        if (rangeEnd.isBefore(rangeStart)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "endDate cannot be before startDate");
        }

        List<Employee> scopedEmployees = empRepo.findByIsActiveTrueAndIsDeletedFalse().stream()
                .filter(emp -> isEmployeeVisible(viewer, emp))
                .filter(emp -> branchId == null || branchId.equals(scopeHelper.resolveBranchId(emp)))
                .filter(emp -> departmentId == null || departmentId.equals(scopeHelper.resolveDepartmentId(emp)))
                .filter(emp -> matchesSearch(emp, search))
                .sorted(Comparator.comparing(Employee::getFullName, String.CASE_INSENSITIVE_ORDER))
                .toList();

        if (scopedEmployees.isEmpty()) {
            return List.of();
        }

        List<Attendance> rawAttendances = attendanceRepo.findByDateBetween(rangeStart, rangeEnd);
        Map<String, Attendance> attendanceByEmpDate = new HashMap<>();
        if (rawAttendances != null) {
            for (Attendance a : rawAttendances) {
                if (a == null || Boolean.TRUE.equals(a.getIsDeleted())
                        || a.getEmployee() == null || a.getEmployee().getId() == null || a.getDate() == null) {
                    continue;
                }
                attendanceByEmpDate.put(a.getEmployee().getId() + "|" + a.getDate(), a);
            }
        }

        AttendancePolicy activePolicy = policyRepo.findFirstByIsActiveTrueOrderByIdDesc().orElse(null);
        AttendancePolicyEngine.EffectiveRules defaultRules = policyEngine.resolveEffectiveRules(activePolicy, null);
        List<Holiday> activeHolidays = calendarSupport.fetchActiveHolidays(rangeStart, rangeEnd);
        Map<Long, Map<LocalDate, Leave>> approvedLeavesByEmpDate = indexApprovedLeaves(rangeStart, rangeEnd);
        Map<Long, Set<LocalDate>> approvedClientSiteByEmp =
                calendarSupport.resolveApprovedClientSiteDatesByEmployee(rangeStart, rangeEnd);

        String normalizedStatusFilter = (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status.trim()))
                ? status.trim().toUpperCase(Locale.ROOT)
                : null;

        List<AllEmployeeAttendanceResponse> results = new ArrayList<>();
        for (LocalDate d = rangeEnd; !d.isBefore(rangeStart); d = d.minusDays(1)) {
            for (Employee emp : scopedEmployees) {
                Attendance att = attendanceByEmpDate.get(emp.getId() + "|" + d);
                if (att == null && emp.getJoiningDate() != null && d.isBefore(emp.getJoiningDate())) {
                    continue;
                }

                Holiday matchedHoliday = findHolidayForEmployee(emp, d, activeHolidays);
                Leave matchedLeave = approvedLeavesByEmpDate
                        .getOrDefault(emp.getId(), Map.of())
                        .get(d);
                boolean isClientSiteApproved = approvedClientSiteByEmp
                        .getOrDefault(emp.getId(), Set.of())
                        .contains(d);
                boolean isWeeklyOff = calendarSupport.isWeeklyOff(d, activePolicy, emp);

                AllEmployeeAttendanceResponse row = buildRow(
                        emp, d, att, matchedHoliday, matchedLeave, isClientSiteApproved, isWeeklyOff, defaultRules);

                if (normalizedStatusFilter == null || normalizedStatusFilter.equalsIgnoreCase(row.getStatus())) {
                    results.add(row);
                }
            }
        }

        return results;
    }

    private AllEmployeeAttendanceResponse buildRow(
            Employee emp,
            LocalDate date,
            Attendance att,
            Holiday holiday,
            Leave leave,
            boolean isClientSiteApproved,
            boolean isWeeklyOff,
            AttendancePolicyEngine.EffectiveRules rules) {

        String resolvedStatus;
        if (att != null) {
            if (att.getCheckIn() == null && holiday != null
                    && (att.getStatus() == null || att.getStatus() == AttendanceStatus.ABSENT)) {
                resolvedStatus = AttendanceStatus.HOLIDAY.name();
            } else if (att.getCheckIn() == null && isClientSiteApproved
                    && (att.getStatus() == null || att.getStatus() == AttendanceStatus.ABSENT)) {
                resolvedStatus = AttendanceStatus.PRESENT.name();
            } else {
                resolvedStatus = att.getStatus() != null ? att.getStatus().name() : AttendanceStatus.ABSENT.name();
            }
        } else if (holiday != null) {
            resolvedStatus = AttendanceStatus.HOLIDAY.name();
        } else if (leave != null) {
            resolvedStatus = calendarSupport.isHalfDayLeave(leave)
                    ? AttendanceStatus.HALF_DAY.name()
                    : AttendanceStatus.LEAVE.name();
        } else if (isClientSiteApproved) {
            resolvedStatus = AttendanceStatus.PRESENT.name();
        } else if (isWeeklyOff) {
            resolvedStatus = "WEEKEND";
        } else {
            resolvedStatus = "NOT_MARKED";
        }

        long lateMinutes = 0L;
        String lateBy = null;
        if (att != null && Boolean.TRUE.equals(att.getIsLate()) && att.getCheckIn() != null && rules != null) {
            LocalTime lateThreshold = rules.shiftStart().plusMinutes(rules.graceMinutes());
            if (att.getCheckIn().isAfter(lateThreshold)) {
                lateMinutes = Duration.between(rules.shiftStart(), att.getCheckIn()).toMinutes();
                lateBy = lateMinutes + "m";
            }
        }

        return AllEmployeeAttendanceResponse.builder()
                .id(att != null ? att.getId() : null)
                .employeeId(emp.getId())
                .employeeCode(emp.getEmployeeCode())
                .employeeName(emp.getFullName())
                .roleName(emp.getRole() != null ? emp.getRole().getName() : null)
                .departmentId(scopeHelper.resolveDepartmentId(emp))
                .departmentName(scopeHelper.resolveDepartmentName(emp))
                .branchId(scopeHelper.resolveBranchId(emp))
                .branchName(scopeHelper.resolveBranchName(emp))
                .date(date)
                .checkIn(att != null ? att.getCheckIn() : null)
                .checkOut(att != null ? att.getCheckOut() : null)
                .workingHours(att != null && att.getWorkingHours() != null ? att.getWorkingHours() : 0.0)
                .overtimeHours(att != null && att.getOvertimeHours() != null ? att.getOvertimeHours() : 0.0)
                .status(resolvedStatus)
                .holidayName(holiday != null ? holiday.getName() : null)
                .isLate(att != null && Boolean.TRUE.equals(att.getIsLate()))
                .isEarlyExit(att != null && Boolean.TRUE.equals(att.getIsEarlyExit()))
                .lateMinutes(lateMinutes)
                .lateBy(lateBy)
                .shiftName(rules != null ? rules.shiftName() : null)
                .isManualEntry(att != null && Boolean.TRUE.equals(att.getIsManualEntry()))
                .onSite(isClientSiteApproved)
                .build();
    }

    private boolean isEmployeeVisible(Employee viewer, Employee target) {
        if (scopeHelper.isAdmin(viewer)) {
            return true;
        }
        if (scopeHelper.isSameEmployee(viewer, target)) {
            return true;
        }
        if (scopeHelper.isHr(viewer)) {
            return scopeHelper.isEmployeeInHrScope(viewer, target);
        }
        return scopeHelper.isDirectManager(viewer, target);
    }

    private boolean matchesSearch(Employee emp, String search) {
        if (search == null || search.isBlank()) {
            return true;
        }
        String q = search.trim().toLowerCase(Locale.ROOT);
        if (emp.getFullName().toLowerCase(Locale.ROOT).contains(q)) return true;
        if (emp.getEmployeeCode() != null && emp.getEmployeeCode().toLowerCase(Locale.ROOT).contains(q)) return true;
        if (emp.getEmail() != null && emp.getEmail().toLowerCase(Locale.ROOT).contains(q)) return true;
        String dept = scopeHelper.resolveDepartmentName(emp);
        if (dept != null && dept.toLowerCase(Locale.ROOT).contains(q)) return true;
        String branch = scopeHelper.resolveBranchName(emp);
        return branch != null && branch.toLowerCase(Locale.ROOT).contains(q);
    }

    private Holiday findHolidayForEmployee(Employee emp, LocalDate date, List<Holiday> activeHolidays) {
        if (activeHolidays == null || activeHolidays.isEmpty()) {
            return null;
        }
        Long empBranchId = scopeHelper.resolveBranchId(emp);
        for (Holiday h : activeHolidays) {
            if (h != null && date.equals(h.getDate())) {
                if (h.getBranch() == null || (empBranchId != null && empBranchId.equals(h.getBranch().getId()))) {
                    return h;
                }
            }
        }
        return null;
    }

    private Map<Long, Map<LocalDate, Leave>> indexApprovedLeaves(LocalDate start, LocalDate end) {
        List<Leave> leaves = leaveRepo.findOverlappingLeaves(start, end);
        Map<Long, Map<LocalDate, Leave>> byEmp = new HashMap<>();
        if (leaves == null) {
            return byEmp;
        }
        for (Leave l : leaves) {
            if (l == null || Boolean.TRUE.equals(l.getIsDeleted())
                    || l.getStatus() != LeaveStatus.APPROVED
                    || l.getEmployee() == null || l.getEmployee().getId() == null
                    || l.getStartDate() == null || l.getEndDate() == null) {
                continue;
            }
            LocalDate s = l.getStartDate().isBefore(start) ? start : l.getStartDate();
            LocalDate e = l.getEndDate().isAfter(end) ? end : l.getEndDate();
            Map<LocalDate, Leave> empMap = byEmp.computeIfAbsent(l.getEmployee().getId(), k -> new HashMap<>());
            for (LocalDate d = s; !d.isAfter(e); d = d.plusDays(1)) {
                Leave existing = empMap.get(d);
                if (existing == null || (calendarSupport.isHalfDayLeave(existing) && !calendarSupport.isHalfDayLeave(l))) {
                    empMap.put(d, l);
                }
            }
        }
        return byEmp;
    }
}
