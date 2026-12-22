package com.hrms.task.infrastructure;

import com.hrms.task.domain.TaskDeadlineExtension;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface TaskDeadlineExtensionRepository extends JpaRepository<TaskDeadlineExtension, Long> {

    List<TaskDeadlineExtension> findByTask_IdOrderByCreatedAtDesc(Long taskId);

    boolean existsByTask_IdAndEmployee_IdAndLeaveRequestIdAndApprovalStatusIn(
            Long taskId, Long employeeId, Long leaveRequestId, Collection<String> statuses);

    List<TaskDeadlineExtension> findByLeaveRequestIdAndApprovalStatusIn(
            Long leaveRequestId, Collection<String> statuses);

    @Query("""
        SELECT ext FROM TaskDeadlineExtension ext
        JOIN FETCH ext.task t
        JOIN FETCH ext.employee emp
        WHERE ext.approvalStatus = 'PENDING'
          AND (t.isDeleted = false OR t.isDeleted IS NULL)
          AND (t.isArchived = false OR t.isArchived IS NULL)
        ORDER BY ext.createdAt DESC
    """)
    List<TaskDeadlineExtension> findAllPendingWithDetails();

    @Query("""
        SELECT ext FROM TaskDeadlineExtension ext
        JOIN FETCH ext.task t
        JOIN FETCH ext.employee emp
        LEFT JOIN FETCH t.assignedBy ab
        LEFT JOIN FETCH emp.manager em
        LEFT JOIN FETCH t.assignedTo primaryAssignee
        LEFT JOIN FETCH primaryAssignee.manager primaryMgr
        WHERE ext.approvalStatus = 'PENDING'
          AND (t.isDeleted = false OR t.isDeleted IS NULL)
          AND (t.isArchived = false OR t.isArchived IS NULL)
          AND (
              ab.id = :managerId
              OR em.id = :managerId
              OR primaryMgr.id = :managerId
              OR EXISTS (
                  SELECT 1 FROM TaskAssignment ta
                  WHERE ta.task.id = t.id
                    AND ta.isActive = true
                    AND ta.assignee.manager.id = :managerId
              )
          )
          AND NOT (primaryAssignee.id = :managerId AND (primaryMgr.id IS NULL OR primaryMgr.id <> :managerId))
        ORDER BY ext.createdAt DESC
    """)
    List<TaskDeadlineExtension> findPendingForManager(@Param("managerId") Long managerId);
}
