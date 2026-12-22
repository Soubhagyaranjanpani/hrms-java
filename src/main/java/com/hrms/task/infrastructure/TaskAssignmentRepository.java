package com.hrms.task.infrastructure;

import com.hrms.task.domain.TaskAssignment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TaskAssignmentRepository extends JpaRepository<TaskAssignment, Long> {

    List<TaskAssignment> findByTask_IdAndIsActiveTrueOrderByIsPrimaryDescAssignedAtAsc(Long taskId);

    @Query("SELECT a FROM TaskAssignment a " +
           "JOIN FETCH a.assignee e " +
           "LEFT JOIN FETCH e.role " +
           "LEFT JOIN FETCH e.department " +
           "WHERE a.task.id IN :taskIds AND a.isActive = true")
    List<TaskAssignment> findByTask_IdInAndIsActiveTrue(@Param("taskIds") Collection<Long> taskIds);

    Optional<TaskAssignment> findByTask_IdAndAssignee_IdAndIsActiveTrue(Long taskId, Long assigneeId);

    Optional<TaskAssignment> findFirstByTask_IdAndAssignee_IdAndIsActiveTrueOrderByIsPrimaryDescIdAsc(Long taskId, Long assigneeId);

    @Query("SELECT DISTINCT a.task.id FROM TaskAssignment a WHERE a.assignee.id = :assigneeId AND a.isActive = true")
    List<Long> findActiveTaskIdsByAssigneeId(@Param("assigneeId") Long assigneeId);

    @Query("SELECT DISTINCT a.task.id FROM TaskAssignment a WHERE a.assignee.id IN :assigneeIds AND a.isActive = true")
    List<Long> findActiveTaskIdsByAssigneeIds(@Param("assigneeIds") Collection<Long> assigneeIds);

    @Query("SELECT a.assignee.id, COUNT(DISTINCT a.task.id) FROM TaskAssignment a " +
           "WHERE a.isActive = true AND a.assignee.id IN :assigneeIds " +
           "AND a.assignmentStatus IN ('PENDING_APPROVAL','IN_PROGRESS','IN_REVIEW','CHANGE_REQUESTED') " +
           "GROUP BY a.assignee.id")
    List<Object[]> countActiveWorkloadByAssigneeIds(@Param("assigneeIds") Collection<Long> assigneeIds);

    @Query("SELECT a FROM TaskAssignment a " +
           "JOIN FETCH a.task t " +
           "LEFT JOIN FETCH t.parentTask " +
           "LEFT JOIN FETCH t.department " +
           "LEFT JOIN FETCH t.branch " +
           "WHERE a.assignee.id = :assigneeId AND a.isActive = true " +
           "AND (t.isDeleted = false OR t.isDeleted IS NULL)")
    List<TaskAssignment> findActiveWithTaskByAssigneeId(@Param("assigneeId") Long assigneeId);

    @Query("SELECT a FROM TaskAssignment a " +
           "JOIN FETCH a.task t " +
           "JOIN FETCH a.assignee e " +
           "LEFT JOIN FETCH t.parentTask " +
           "LEFT JOIN FETCH t.department " +
           "LEFT JOIN FETCH t.branch " +
           "WHERE a.assignee.id IN :assigneeIds AND a.isActive = true " +
           "AND (t.isDeleted = false OR t.isDeleted IS NULL) " +
           "AND (t.isArchived = false OR t.isArchived IS NULL)")
    List<TaskAssignment> findActiveWithTaskByAssigneeIds(@Param("assigneeIds") Collection<Long> assigneeIds);

    @Query("SELECT a.task.id FROM TaskAssignment a " +
           "JOIN a.assignee e " +
           "WHERE a.isActive = true AND e.manager.id = :managerId " +
           "AND (a.task.isDeleted = false OR a.task.isDeleted IS NULL)")
    List<Long> findActiveTaskIdsByAssigneeManagerId(@Param("managerId") Long managerId);
}
