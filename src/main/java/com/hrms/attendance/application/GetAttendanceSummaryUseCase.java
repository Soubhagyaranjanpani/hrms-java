package com.hrms.attendance.application;

import com.hrms.attendance.domain.Attendance;
import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.attendance.domain.AttendanceStatus;
import com.hrms.attendance.dto.AttendanceSummaryResponse;
import com.hrms.attendance.infrastructure.AttendanceRepository;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.Leave;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class GetAttendanceSummaryUseCase {

    private final AttendanceRepository attendanceRepo;
    private final EmployeeRepository empRepo;
    private final AttendancePolicyService policyService;
    private final AttendanceCalendarSupport calendarSupport;

    @Transactional(readOnly = true)
    public AttendanceSummaryResponse execute(String email, int month, int year) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Authenticated employee email is required");
        }
        if (month < 1 || month > 12) {
            throw new IllegalArgumentException("Month must be between 1 and 12");
        }
        if (year < 1970 || year > 2100) {
            throw new IllegalArgumentException("Year is out of valid range");
        }

        Employee emp = empRepo.findByEmail(email)
                .filter(e -> !Boolean.TRUE.equals(e.getIsDeleted()))
                .orElseThrow(() -> new NoSuchElementException("Employee not found"));

        if (!Boolean.TRUE.equals(emp.getIsActive())) {
            throw new IllegalStateException("Employee account is inactive");
        }

        LocalDate start = LocalDate.of(year, month, 1);
        LocalDate end = start.withDayOfMonth(start.lengthOfMonth());
        LocalDate today = currentDate();

        AttendancePolicy activePolicy = policyService.findActiveOptional().orElse(null);
        List<Attendance> list = attendanceRepo
                .findByEmployeeAndDateBetweenAndIsDeletedFalse(emp, start, end);
        List<Leave> approvedLeaves = calendarSupport.getApprovedLeaves(emp, start, end);
        Map<LocalDate, Leave> leaveByDate = calendarSupport.indexApprovedLeavesByDate(approvedLeaves, start, end);
        Set<LocalDate> holidays = calendarSupport.resolveHolidayDatesForEmployee(emp, start, end);
        Set<LocalDate> approvedClientSiteDates = calendarSupport.resolveApprovedClientSiteDates(emp.getId(), start, end);

        Map<LocalDate, Attendance> attendanceByDate = new HashMap<>(list.size() * 2 + 1);
        for (Attendance a : list) {
            if (a != null && a.getDate() != null) {
                attendanceByDate.put(a.getDate(), a);
            }
        }

        AttendanceSummaryResponse res = new AttendanceSummaryResponse();
        double totalHours = 0.0;

        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            Attendance att = attendanceByDate.get(d);
            if (att != null && att.getWorkingHours() != null && att.getWorkingHours() > 0) {
                totalHours += att.getWorkingHours();
            }

            if (emp.getJoiningDate() != null && d.isBefore(emp.getJoiningDate())) {
                continue;
            }

            boolean isHoliday = holidays.contains(d);
            boolean isWeeklyOff = calendarSupport.isWeeklyOff(d, activePolicy, emp);
            Leave leave = leaveByDate.get(d);

            if (leave != null) {
                if (!calendarSupport.isHalfDayLeave(leave)) {
                    if (!isHoliday && !isWeeklyOff) {
                        res.setLeaveDays(res.getLeaveDays() + 1);
                    }
                    continue;
                }
                // Half-day approved leave
                if (att != null && att.getCheckIn() != null) {
                    res.setHalfDays(res.getHalfDays() + 1);
                } else if (!isHoliday && !isWeeklyOff) {
                    res.setLeaveDays(res.getLeaveDays() + 1);
                }
                continue;
            }

            if (isHoliday || isWeeklyOff) {
                if (att != null && att.getCheckIn() != null && att.getStatus() != null) {
                    if (att.getStatus() == AttendanceStatus.PRESENT) {
                        res.setPresentDays(res.getPresentDays() + 1);
                    } else if (att.getStatus() == AttendanceStatus.HALF_DAY) {
                        res.setHalfDays(res.getHalfDays() + 1);
                    }
                }
                continue;
            }

            if (att != null && att.getStatus() != null && att.getStatus() != AttendanceStatus.ABSENT) {
                switch (att.getStatus()) {
                    case PRESENT -> res.setPresentDays(res.getPresentDays() + 1);
                    case HALF_DAY -> res.setHalfDays(res.getHalfDays() + 1);
                    case LEAVE -> res.setLeaveDays(res.getLeaveDays() + 1);
                    default -> {
                    }
                }
                continue;
            }

            if (!d.isAfter(today) && approvedClientSiteDates.contains(d)) {
                res.setPresentDays(res.getPresentDays() + 1);
                continue;
            }

            if ((att != null && att.getStatus() == AttendanceStatus.ABSENT && !d.isAfter(today))
                    || (att == null && d.isBefore(today))) {
                res.setAbsentDays(res.getAbsentDays() + 1);
            }
        }

        res.setTotalWorkingHours(Math.round(totalHours * 100.0) / 100.0);
        return res;
    }

    protected LocalDate currentDate() {
        return LocalDate.now();
    }
}
