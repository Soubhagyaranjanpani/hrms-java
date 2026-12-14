package com.hrms.leave.infrastructure;

import com.hrms.employee.domain.Employee;
import com.hrms.leave.domain.LeaveBalance;
import com.hrms.leave.domain.LeaveType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface LeaveBalanceRepository extends JpaRepository<LeaveBalance, Long> {

    Optional<LeaveBalance> findByEmployeeAndLeaveTypeAndYear(
            Employee employee,
            LeaveType leaveType,
            Integer year
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT lb FROM LeaveBalance lb
        WHERE lb.employee = :employee
        AND lb.leaveType = :leaveType
        AND lb.year = :year
    """)
    Optional<LeaveBalance> findForUpdate(@Param("employee") Employee employee,
                                         @Param("leaveType") LeaveType leaveType,
                                         @Param("year") Integer year);

    List<LeaveBalance> findByLeaveType(LeaveType leaveType);

    List<LeaveBalance> findByEmployee(Employee employee);

    List<LeaveBalance> findByEmployeeAndYear(Employee employee, Integer year);

    Optional<LeaveBalance> findByEmployeeAndLeaveType(Employee emp, LeaveType lt);


    // 🔥 ADD THIS (FIX)
    Optional<LeaveBalance> findTopByEmployee_IdOrderByYearDesc(Long employeeId);

    boolean existsByEmployeeAndLeaveType(Employee employee, LeaveType leaveType);

    long countByLeaveType_IdAndUsedGreaterThan(Long leaveTypeId, Double used);

    void deleteByLeaveType_Id(Long leaveTypeId);
}
