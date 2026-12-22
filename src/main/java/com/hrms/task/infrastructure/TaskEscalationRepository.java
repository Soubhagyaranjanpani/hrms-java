package com.hrms.task.infrastructure;

import com.hrms.task.domain.Task;
import com.hrms.task.domain.TaskEscalation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Set;

public interface TaskEscalationRepository extends JpaRepository<TaskEscalation, Long> {
    List<TaskEscalation> findByTask(Task task);

    @Query("SELECT DISTINCT e.task.id FROM TaskEscalation e WHERE e.status = :status AND e.task IS NOT NULL")
    Set<Long> findTaskIdsByStatus(@Param("status") String status);
}
