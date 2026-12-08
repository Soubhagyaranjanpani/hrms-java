package com.hrms.attendance.infrastructure;

import com.hrms.attendance.domain.AttendancePolicy;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface AttendancePolicyRepository
        extends JpaRepository<AttendancePolicy, Long> {

    List<AttendancePolicy> findByIsActiveTrue();

    Optional<AttendancePolicy>
    findFirstByIsActiveTrueOrderByIdDesc();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM AttendancePolicy p WHERE p.id = :id")
    Optional<AttendancePolicy> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM AttendancePolicy p WHERE p.isActive = true ORDER BY p.id DESC")
    List<AttendancePolicy> findActiveForUpdate();
}