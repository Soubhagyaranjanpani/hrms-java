package com.hrms.leave.infrastructure;

import com.hrms.leave.domain.LeavePolicy;
import com.hrms.leave.domain.LeaveType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface LeavePolicyRepository extends JpaRepository<LeavePolicy, Long> {

    Optional<LeavePolicy> findByLeaveType(LeaveType leaveType);

    List<LeavePolicy> findByIsActiveTrue();

    Optional<LeavePolicy> findByLeaveTypeAndIsActiveTrue(LeaveType leaveType);

    @Query("select p.leaveType.id from LeavePolicy p where p.id = :policyId")
    Optional<Long> findLeaveTypeIdByPolicyId(@Param("policyId") Long policyId);

    @Modifying(flushAutomatically = true)
    @Query("""
            update LeavePolicy p
               set p.isActive = false
             where p.leaveType.id = :leaveTypeId
               and p.id <> :policyId
               and p.isActive = true
            """)
    int deactivateOtherPolicies(
            @Param("leaveTypeId") Long leaveTypeId,
            @Param("policyId") Long policyId
    );

    @Modifying
    @Query("update LeavePolicy p set p.isActive = false where p.leaveType.id = :leaveTypeId")
    void deactivateByLeaveType(@Param("leaveTypeId") Long leaveTypeId);

    @Modifying
    @Query("update LeavePolicy p set p.isActive = false")
    void deactivateAll();

    @Modifying
    @Query("update LeavePolicy p set p.isActive = true where p.id = :id")
    void activateById(@Param("id") Long id);

    void deleteByLeaveType_Id(Long leaveTypeId);
}