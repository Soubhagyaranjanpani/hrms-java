package com.hrms.attendance.infrastructure;

import com.hrms.attendance.domain.Attendance;
import com.hrms.employee.domain.Employee;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface AttendanceRepository extends JpaRepository<Attendance, Long> {

    Optional<Attendance> findByEmployeeAndDate(Employee employee, LocalDate date);

    Optional<Attendance> findByEmployeeAndDateAndIsDeletedFalse(Employee employee, LocalDate date);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Attendance a WHERE a.id = :id")
    Optional<Attendance> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Attendance a WHERE a.employee = :employee AND a.date = :date")
    Optional<Attendance> findByEmployeeAndDateForUpdate(
            @Param("employee") Employee employee,
            @Param("date") LocalDate date
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM Employee e WHERE e.id = :employeeId")
    Optional<Employee> lockEmployeeById(@Param("employeeId") Long employeeId);

    Optional<Attendance> findFirstByEmployeeAndCheckInIsNotNullAndCheckOutIsNullAndIsDeletedFalseOrderByDateDesc(
            Employee employee
    );

    List<Attendance> findByEmployee(Employee employee);

    List<Attendance> findByEmployeeAndIsDeletedFalseOrderByDateDesc(Employee employee);

    List<Attendance> findByEmployeeAndDateBetween(Employee emp, LocalDate start, LocalDate end);

    List<Attendance> findByDate(LocalDate now);

    List<Attendance> findByDateAndIsDeletedFalse(LocalDate date);

    List<Attendance> findByEmployeeAndDateBetweenAndIsDeletedFalse(
            Employee employee,
            LocalDate start,
            LocalDate end
    );

    List<Attendance> findByDateBetween(LocalDate startDate, LocalDate endDate);

    @Query("SELECT a.employee.id FROM Attendance a WHERE a.date = :date AND (a.isDeleted = false OR a.isDeleted IS NULL)")
    List<Long> findEmployeeIdsWithAttendanceOnDate(@Param("date") LocalDate date);

    @Query("""
        SELECT a FROM Attendance a
        WHERE a.date = :date
          AND a.checkIn IS NOT NULL
          AND a.checkOut IS NULL
          AND (a.isDeleted = false OR a.isDeleted IS NULL)
          AND a.status NOT IN (com.hrms.attendance.domain.AttendanceStatus.LEAVE,
                               com.hrms.attendance.domain.AttendanceStatus.HOLIDAY)
        """)
    List<Attendance> findOpenAttendancesByDate(@Param("date") LocalDate date);
}
