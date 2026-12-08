package com.hrms.attendance.application;

import com.hrms.attendance.domain.Attendance;
import com.hrms.attendance.domain.AttendanceStatus;
import com.hrms.attendance.dto.AttendanceResponse;
import com.hrms.attendance.infrastructure.AttendanceRepository;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.NoSuchElementException;

@Service
@RequiredArgsConstructor
public class GetMyAttendanceUseCase {

    private final AttendanceRepository attendanceRepo;
    private final EmployeeRepository empRepo;

    @Transactional(readOnly = true)
    public List<AttendanceResponse> execute(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Authenticated employee email is required");
        }

        Employee emp = empRepo.findByEmail(email)
                .filter(e -> !Boolean.TRUE.equals(e.getIsDeleted()))
                .orElseThrow(() -> new NoSuchElementException("Employee not found"));

        if (!Boolean.TRUE.equals(emp.getIsActive())) {
            throw new IllegalStateException("Employee account is inactive");
        }

        return attendanceRepo.findByEmployeeAndIsDeletedFalseOrderByDateDesc(emp)
                .stream()
                .map(a -> map(a, emp))
                .toList();
    }

    private AttendanceResponse map(Attendance a, Employee emp) {
        AttendanceResponse r = new AttendanceResponse();
        r.setId(a.getId());
        r.setEmployeeName(emp.getFirstName());
        r.setDate(a.getDate());
        r.setCheckIn(a.getCheckIn());
        r.setCheckOut(a.getCheckOut());
        r.setWorkingHours(a.getWorkingHours());
        r.setOvertimeHours(a.getOvertimeHours());
        r.setStatus(a.getStatus() != null ? a.getStatus().name() : AttendanceStatus.ABSENT.name());
        return r;
    }
}
