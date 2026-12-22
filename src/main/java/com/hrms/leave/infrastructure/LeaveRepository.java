package com.hrms.leave.infrastructure;

import com.hrms.employee.domain.Employee;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.dto.LeaveResponse;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface LeaveRepository extends JpaRepository<Leave, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT l FROM Leave l WHERE l.id = :id")
    Optional<Leave> findByIdForUpdate(@Param("id") Long id);

    // 🔥 Overlapping leave check (excludes REJECTED and CANCELLED so employee can reapply)
    @Query("""
        SELECT CASE WHEN COUNT(l) > 0 THEN true ELSE false END
        FROM Leave l
        WHERE l.employee.id = :employeeId
        AND (l.isDeleted = false OR l.isDeleted IS NULL)
        AND l.status NOT IN (
            com.hrms.leave.domain.enums.LeaveStatus.REJECTED,
            com.hrms.leave.domain.enums.LeaveStatus.CANCELLED
        )
        AND (
            (:startDate BETWEEN l.startDate AND l.endDate)
            OR (:endDate BETWEEN l.startDate AND l.endDate)
            OR (l.startDate BETWEEN :startDate AND :endDate)
        )
    """)
    boolean existsByEmployeeAndDateRange(@Param("employeeId") Long employeeId,
                                         @Param("startDate") LocalDate startDate,
                                         @Param("endDate") LocalDate endDate);

    // Fetch leaves of employee (handles legacy rows where is_deleted IS NULL)
    @Query("""
        SELECT l FROM Leave l
        WHERE l.employee.id = :employeeId
          AND (l.isDeleted = false OR l.isDeleted IS NULL)
    """)
    List<Leave> findByEmployeeIdAndIsDeletedFalse(@Param("employeeId") Long employeeId);

    @Query("""
        SELECT l FROM Leave l
        WHERE l.employee.id = :employeeId
          AND (l.isDeleted = false OR l.isDeleted IS NULL)
        ORDER BY l.createdAt DESC, l.id DESC
    """)
    List<Leave> findByEmployeeIdAndIsDeletedFalseOrderByCreatedAtDescIdDesc(@Param("employeeId") Long employeeId);

    // Fetch by status
    @Query("""
        SELECT l FROM Leave l
        WHERE l.status = :status
          AND (l.isDeleted = false OR l.isDeleted IS NULL)
    """)
    List<Leave> findByStatusAndIsDeletedFalse(@Param("status") LeaveStatus status);

    // Date range query
    List<Leave> findByStartDateBetweenAndIsDeletedFalse(LocalDate start, LocalDate end);

    @Query("""
        SELECT l FROM Leave l
        WHERE (l.isDeleted = false OR l.isDeleted IS NULL)
          AND l.startDate <= :end
          AND l.endDate >= :start
    """)
    List<Leave> findOverlappingLeaves(@Param("start") LocalDate start, @Param("end") LocalDate end);

    @Query("""
        SELECT l FROM Leave l
        JOIN FETCH l.employee e
        WHERE e.id IN :employeeIds
          AND l.status = :status
          AND (l.isDeleted = false OR l.isDeleted IS NULL)
          AND l.startDate <= :end
          AND l.endDate >= :start
    """)
    List<Leave> findApprovedOverlappingLeavesForEmployees(
            @Param("employeeIds") Collection<Long> employeeIds,
            @Param("status") LeaveStatus status,
            @Param("start") LocalDate start,
            @Param("end") LocalDate end);

    List<Leave> findByEmployeeAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
            Employee employee,
            LocalDate endDate,
            LocalDate startDate
    );

    // 🔥 For attendance integration
    boolean existsByEmployeeAndStartDateLessThanEqualAndEndDateGreaterThanEqual(
            Employee employee,
            LocalDate endDate,
            LocalDate startDate
    );

    List<Leave> findByCurrentApproverAndStatus(Employee approver, LeaveStatus status);

    @Query("""
        SELECT l FROM Leave l
        WHERE l.currentApprover = :approver
          AND l.status = :status
          AND (l.isDeleted = false OR l.isDeleted IS NULL)
    """)
    List<Leave> findByCurrentApproverAndStatusAndIsDeletedFalse(@Param("approver") Employee approver,
                                                                @Param("status") LeaveStatus status);

    @Query("""
        SELECT l FROM Leave l
        WHERE (l.isDeleted = false OR l.isDeleted IS NULL)
          AND l.currentApprover.id = :approverId
          AND (
              l.status = com.hrms.leave.domain.enums.LeaveStatus.PENDING
              OR l.status = com.hrms.leave.domain.enums.LeaveStatus.PENDING_L2
          )
        ORDER BY l.createdAt DESC, l.id DESC
    """)
    List<Leave> findPendingAssignedToApprover(@Param("approverId") Long approverId);

    @Query("""
        SELECT l FROM Leave l
        WHERE (l.isDeleted = false OR l.isDeleted IS NULL)
          AND l.status IN (
              com.hrms.leave.domain.enums.LeaveStatus.PENDING,
              com.hrms.leave.domain.enums.LeaveStatus.PENDING_L2
          )
          AND l.currentApprover IS NULL
    """)
    List<Leave> findPendingWithMissingApprover();

    List<Leave> findByStatus(LeaveStatus status);

    long countByStatus(LeaveStatus status);
    Page<Leave> findByEmployee(Employee emp, Pageable pageable);

    Page<Leave> findByEmployee_Manager(Employee manager, Pageable pageable);

    Page<Leave> findByStatus(LeaveStatus status, Pageable pageable);

    @Query("""
SELECT new com.hrms.leave.dto.LeaveResponse(
    l.id,
    e.firstName,
    lt.name,
    l.startDate,
    l.endDate,
    l.totalDays,
    l.status
)
FROM Leave l
JOIN l.employee e
JOIN l.leaveType lt
WHERE e = :emp
""")
    Page<LeaveResponse> findMyLeaves(Employee emp, Pageable pageable);
    @Query("""
SELECT new com.hrms.leave.dto.LeaveResponse(
    l.id,
    e.firstName,
    lt.name,
    l.startDate,
    l.endDate,
    l.totalDays,
    l.status
)
FROM Leave l
JOIN l.employee e
JOIN l.leaveType lt
WHERE (:status IS NULL OR l.status = :status)
""")
    Page<LeaveResponse> findAllProjected(
            @Param("status") LeaveStatus status,
            Pageable pageable
    );

    @Query("""
        SELECT l FROM Leave l
        WHERE (l.isDeleted = false OR l.isDeleted IS NULL)
    """)
    List<Leave> findByIsDeletedFalse();

    long countByLeaveType_Id(Long leaveTypeId);
}