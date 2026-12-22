package com.hrms.task.infrastructure;

import com.hrms.employee.domain.Employee;
import com.hrms.task.domain.Task;
import com.hrms.task.domain.TaskStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TaskRepository extends JpaRepository<Task, Long>, JpaSpecificationExecutor<Task> {

    @Query("SELECT t FROM Task t WHERE t.assignedTo = :employee AND (t.isDeleted = false OR t.isDeleted IS NULL)")
    List<Task> findByAssignedToAndIsDeletedFalse(@Param("employee") Employee employee);

    @Query("SELECT t FROM Task t WHERE t.department.id = :departmentId AND (t.isDeleted = false OR t.isDeleted IS NULL)")
    List<Task> findByDepartment_IdAndIsDeletedFalse(@Param("departmentId") Long departmentId);

    @Query("SELECT t FROM Task t WHERE (t.isDeleted = false OR t.isDeleted IS NULL) AND t.parentTask IS NULL")
    List<Task> findByIsDeletedFalseAndParentTaskIsNull();

    @Query("SELECT t FROM Task t WHERE t.parentTask = :parentTask AND (t.isDeleted = false OR t.isDeleted IS NULL)")
    List<Task> findByParentTaskAndIsDeletedFalse(@Param("parentTask") Task parentTask);

    @Query("SELECT t FROM Task t WHERE t.parentTask.id = :parentId AND (t.isDeleted = false OR t.isDeleted IS NULL) ORDER BY t.position ASC, t.id ASC")
    List<Task> findByParentTaskIdAndIsDeletedFalse(@Param("parentId") Long parentId);

    List<Task> findByParentTask_Id(Long parentId);

    @Query("SELECT COUNT(t) FROM Task t WHERE t.parentTask.id = :parentId AND (t.isDeleted = false OR t.isDeleted IS NULL)")
    long countActiveSubtasks(@Param("parentId") Long parentId);

    @Query("SELECT COUNT(t) FROM Task t WHERE t.parentTask.id = :parentId " +
           "AND t.status NOT IN (:completedStatus, com.hrms.task.domain.TaskStatus.CANCELLED, com.hrms.task.domain.TaskStatus.REJECTED) " +
           "AND (t.isMandatory = true OR t.isMandatory IS NULL) " +
           "AND (t.isDeleted = false OR t.isDeleted IS NULL) " +
           "AND (t.isArchived = false OR t.isArchived IS NULL)")
    long countIncompleteSubtasks(@Param("parentId") Long parentId, @Param("completedStatus") TaskStatus completedStatus);

    @Query("SELECT t.parentTask.id, COUNT(t), SUM(CASE WHEN t.status = 'COMPLETED' THEN 1 ELSE 0 END) " +
           "FROM Task t WHERE t.parentTask.id IN :parentIds " +
           "AND (t.isDeleted = false OR t.isDeleted IS NULL) " +
           "AND (t.isArchived = false OR t.isArchived IS NULL) " +
           "GROUP BY t.parentTask.id")
    List<Object[]> countSubtasksByParentIds(@Param("parentIds") Collection<Long> parentIds);

    @Query("SELECT t FROM Task t WHERE t.id = :id AND (t.isDeleted = false OR t.isDeleted IS NULL)")
    Optional<Task> findActiveById(@Param("id") Long id);

    @Query("SELECT t FROM Task t WHERE t.dueDate IS NOT NULL " +
            "AND t.dueDate < CURRENT_TIMESTAMP " +
            "AND t.status NOT IN ('COMPLETED','REJECTED','CANCELLED','DRAFT') " +
            "AND (t.isDeleted = false OR t.isDeleted IS NULL)")
    List<Task> findOverdueTasks();

    Long countByAssignedToIdAndIsDeletedFalse(Long employeeId);

    Long countByAssignedToIdAndStatusAndIsDeletedFalse(Long employeeId, TaskStatus status);

    Long countByAssignedToIdAndDueDateBeforeAndStatusNotAndIsDeletedFalse(
            Long employeeId,
            java.time.LocalDateTime now,
            TaskStatus status
    );

    Long countByAssignedToIdAndDueDateBeforeAndStatusNotInAndIsDeletedFalse(
            Long employeeId,
            java.time.LocalDateTime now,
            List<TaskStatus> excludedStatuses
    );

    @Query("""
        SELECT
            COUNT(t),
            SUM(CASE WHEN t.status = 'PENDING_APPROVAL' THEN 1 ELSE 0 END),
            SUM(CASE WHEN t.status = 'COMPLETED' THEN 1 ELSE 0 END),
            SUM(CASE WHEN t.status = 'DRAFT' THEN 1 ELSE 0 END),
            SUM(CASE WHEN t.status = 'IN_PROGRESS' THEN 1 ELSE 0 END),
            SUM(CASE WHEN t.status IN ('IN_REVIEW', 'CHANGE_REQUESTED') THEN 1 ELSE 0 END),
            SUM(CASE WHEN t.dueDate IS NOT NULL
                      AND t.dueDate < CURRENT_TIMESTAMP
                      AND t.status NOT IN ('COMPLETED','REJECTED','CANCELLED','DRAFT') THEN 1 ELSE 0 END)
        FROM Task t WHERE (t.isDeleted = false OR t.isDeleted IS NULL) AND t.parentTask IS NULL
    """)
    Object[] aggregateStats();

    @Query("SELECT t FROM Task t WHERE (t.isDeleted = false OR t.isDeleted IS NULL) ORDER BY t.createdAt DESC")
    List<Task> findTop5ByIsDeletedFalseOrderByCreatedAtDesc();

    @Query("SELECT COUNT(t) FROM Task t WHERE (t.isDeleted = false OR t.isDeleted IS NULL) AND t.parentTask IS NULL")
    long countByIsDeletedFalseAndParentTaskIsNull();

    @Query("SELECT DISTINCT t FROM Task t " +
           "LEFT JOIN FETCH t.assignedTo toEmp " +
           "LEFT JOIN FETCH toEmp.department " +
           "LEFT JOIN FETCH toEmp.role " +
           "LEFT JOIN FETCH toEmp.manager " +
           "LEFT JOIN FETCH toEmp.branch " +
           "LEFT JOIN FETCH t.assignedBy " +
           "LEFT JOIN FETCH t.department " +
           "LEFT JOIN FETCH t.branch " +
           "LEFT JOIN FETCH t.parentTask " +
           "WHERE t.id IN :ids")
    List<Task> findAllWithAssociationsByIdIn(@Param("ids") Collection<Long> ids);

    @Query("SELECT t FROM Task t " +
           "LEFT JOIN FETCH t.parentTask " +
           "LEFT JOIN FETCH t.department " +
           "LEFT JOIN FETCH t.branch " +
           "WHERE (t.isDeleted = false OR t.isDeleted IS NULL) " +
           "AND (t.isArchived = false OR t.isArchived IS NULL) " +
           "AND t.assignedTo.id IN :employeeIds")
    List<Task> findActiveByAssignedToIdIn(@Param("employeeIds") Collection<Long> employeeIds);

    @Query("SELECT DISTINCT t FROM Task t " +
           "LEFT JOIN FETCH t.assignedTo toEmp " +
           "LEFT JOIN FETCH toEmp.department " +
           "LEFT JOIN FETCH toEmp.role " +
           "LEFT JOIN FETCH t.assignedBy " +
           "LEFT JOIN FETCH t.department " +
           "LEFT JOIN FETCH t.branch " +
           "LEFT JOIN FETCH t.parentTask " +
           "WHERE (t.isDeleted = false OR t.isDeleted IS NULL) " +
           "AND (t.isArchived = false OR t.isArchived IS NULL)")
    List<Task> findAllActiveWithAssociations();

    @Query("SELECT DISTINCT t FROM Task t " +
           "LEFT JOIN FETCH t.assignedTo toEmp " +
           "LEFT JOIN FETCH toEmp.department " +
           "LEFT JOIN FETCH toEmp.role " +
           "LEFT JOIN FETCH t.assignedBy " +
           "LEFT JOIN FETCH t.department " +
           "LEFT JOIN FETCH t.branch " +
           "WHERE (t.isDeleted = false OR t.isDeleted IS NULL) " +
           "AND (t.isArchived = false OR t.isArchived IS NULL) " +
           "AND t.parentTask IS NULL")
    List<Task> findActiveParentsWithAssociations();

    @Query("SELECT t FROM Task t WHERE (t.isDeleted = false OR t.isDeleted IS NULL) AND (t.isArchived = false OR t.isArchived IS NULL)")
    List<Task> findByIsDeletedFalse();

    @Query("SELECT t FROM Task t WHERE t.isDeleted = true ORDER BY t.deletedAt DESC, t.updatedAt DESC")
    List<Task> findDeletedTasks();

    @Query("SELECT t.assignedTo.id, COUNT(t) FROM Task t " +
           "WHERE (t.isDeleted = false OR t.isDeleted IS NULL) " +
           "AND (t.isArchived = false OR t.isArchived IS NULL) " +
           "AND t.assignedTo.id IN :employeeIds " +
           "AND t.status IN ('PENDING_APPROVAL','IN_PROGRESS','IN_REVIEW','CHANGE_REQUESTED') " +
           "GROUP BY t.assignedTo.id")
    List<Object[]> countActiveWorkloadByEmployeeIds(@Param("employeeIds") Collection<Long> employeeIds);

    @Query("""
        SELECT
            t.assignedTo.id,
            COUNT(t),
            SUM(CASE WHEN t.status = 'PENDING_APPROVAL' THEN 1 ELSE 0 END),
            SUM(CASE WHEN t.status = 'IN_PROGRESS' THEN 1 ELSE 0 END),
            SUM(CASE WHEN t.status = 'COMPLETED' THEN 1 ELSE 0 END),
            SUM(CASE WHEN t.dueDate IS NOT NULL
                      AND t.dueDate < CURRENT_TIMESTAMP
                      AND t.status NOT IN ('COMPLETED','REJECTED','CANCELLED','DRAFT') THEN 1 ELSE 0 END)
        FROM Task t
        WHERE (t.isDeleted = false OR t.isDeleted IS NULL)
          AND (t.isArchived = false OR t.isArchived IS NULL)
          AND t.assignedTo.id IN :employeeIds
        GROUP BY t.assignedTo.id
    """)
    List<Object[]> aggregateTaskStatsByEmployeeIds(@Param("employeeIds") Collection<Long> employeeIds);
}
