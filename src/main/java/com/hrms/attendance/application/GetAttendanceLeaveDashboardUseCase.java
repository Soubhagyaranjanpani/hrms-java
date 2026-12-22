package com.hrms.attendance.application;

import com.hrms.attendance.domain.Attendance;
import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.attendance.domain.AttendanceStatus;
import com.hrms.attendance.dto.AttendanceLeaveDashboardResponse;
import com.hrms.attendance.infrastructure.AttendanceRepository;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.Leave;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;

@Service
@RequiredArgsConstructor
public class GetAttendanceLeaveDashboardUseCase {

    private final AttendanceRepository attendanceRepo;
    private final EmployeeRepository employeeRepo;
    private final AttendancePolicyService policyService;
    private final AttendanceCalendarSupport calendarSupport;

    @Transactional(readOnly = true)
    public List<AttendanceLeaveDashboardResponse> execute(
            String email,
            int month,
            int year) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Authenticated employee email is required");
        }
        if (month < 1 || month > 12) {
            throw new IllegalArgumentException("Month must be between 1 and 12");
        }
        if (year < 1970 || year > 2100) {
            throw new IllegalArgumentException("Year is out of valid range");
        }

        Employee employee = employeeRepo.findByEmail(email)
                .filter(e -> !Boolean.TRUE.equals(e.getIsDeleted()))
                .orElseThrow(() -> new NoSuchElementException("Employee not found"));

        if (!Boolean.TRUE.equals(employee.getIsActive())) {
            throw new IllegalStateException("Employee account is inactive");
        }

        LocalDate start = LocalDate.of(year, month, 1);
        LocalDate end = start.withDayOfMonth(start.lengthOfMonth());
        LocalDate today = currentDate();

        AttendancePolicy activePolicy = policyService.findActiveOptional().orElse(null);
        List<Attendance> attendanceList =
                attendanceRepo.findByEmployeeAndDateBetweenAndIsDeletedFalse(employee, start, end);
        List<Leave> approvedLeaves = calendarSupport.getApprovedLeaves(employee, start, end);
        Map<LocalDate, Leave> leaveByDate = calendarSupport.indexApprovedLeavesByDate(approvedLeaves, start, end);
        Set<LocalDate> holidays = calendarSupport.resolveHolidayDatesForEmployee(employee, start, end);
        Set<LocalDate> approvedClientSiteDates =
                calendarSupport.resolveApprovedClientSiteDates(employee.getId(), start, end);

        Map<LocalDate, Attendance> attendanceMap = new HashMap<>(attendanceList.size() * 2 + 1);
        for (Attendance a : attendanceList) {
            if (a != null && a.getDate() != null) {
                attendanceMap.put(a.getDate(), a);
            }
        }

        List<AttendanceLeaveDashboardResponse> result = new ArrayList<>(start.lengthOfMonth());

        for (LocalDate date = start; !date.isAfter(end); date = date.plusDays(1)) {
            LocalDate currentDate = date;

            AttendanceLeaveDashboardResponse res = new AttendanceLeaveDashboardResponse();
            res.setDate(currentDate);

            Leave leave = leaveByDate.get(currentDate);
            Attendance att = attendanceMap.get(currentDate);

            if (employee.getJoiningDate() != null
                    && currentDate.isBefore(employee.getJoiningDate())
                    && (att == null || att.getCheckIn() == null)) {
                res.setStatus("PENDING");
            } else if (leave != null && !calendarSupport.isHalfDayLeave(leave)) {
                res.setStatus("LEAVE");
                if (leave.getLeaveType() != null) {
                    res.setLeaveType(leave.getLeaveType().getName());
                }
            } else if (!currentDate.isAfter(today) && approvedClientSiteDates.contains(currentDate)) {
                res.setStatus(AttendanceStatus.PRESENT.name());
                res.setOnSite(true);
                if (att != null && att.getWorkingHours() != null) {
                    res.setWorkingHours(att.getWorkingHours());
                }
            } else if (holidays.contains(currentDate)) {
                res.setStatus("HOLIDAY");
            } else if (calendarSupport.isWeeklyOff(currentDate, activePolicy, employee)) {
                res.setStatus("WEEKEND");
            } else if (leave != null) {
                // Approved half-day leave
                if (leave.getLeaveType() != null) {
                    res.setLeaveType(leave.getLeaveType().getName());
                }
                if (att != null && att.getCheckIn() != null) {
                    res.setStatus(AttendanceStatus.HALF_DAY.name());
                    res.setWorkingHours(att.getWorkingHours());
                } else {
                    res.setStatus("LEAVE");
                }
            } else if (att != null && att.getStatus() != null && att.getStatus() != AttendanceStatus.ABSENT) {
                res.setStatus(att.getStatus().name());
                res.setWorkingHours(att.getWorkingHours());
                if (approvedClientSiteDates.contains(currentDate)) {
                    res.setOnSite(true);
                }
            } else if (!currentDate.isAfter(today) && approvedClientSiteDates.contains(currentDate)) {
                res.setStatus(AttendanceStatus.PRESENT.name());
                res.setOnSite(true);
            } else if (!currentDate.isAfter(today) && att != null && att.getStatus() == AttendanceStatus.ABSENT) {
                res.setStatus(AttendanceStatus.ABSENT.name());
                res.setWorkingHours(att.getWorkingHours());
            } else if (currentDate.isAfter(today) || currentDate.equals(today)) {
                res.setStatus("PENDING");
            } else {
                res.setStatus("ABSENT");
            }

            result.add(res);
        }

        return result;
    }

    protected LocalDate currentDate() {
        return LocalDate.now();
    }
}