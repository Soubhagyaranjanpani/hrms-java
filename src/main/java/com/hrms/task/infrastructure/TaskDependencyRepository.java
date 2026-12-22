package com.hrms.task.infrastructure;

import com.hrms.task.domain.Task;
import com.hrms.task.domain.TaskDependency;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface TaskDependencyRepository extends JpaRepository<TaskDependency, Long> {

    List<TaskDependency> findByTask(Task task);

    @Query("SELECT d FROM TaskDependency d JOIN FETCH d.dependsOnTask dep WHERE d.task.id = :taskId AND (dep.isDeleted = false OR dep.isDeleted IS NULL)")
    List<TaskDependency> findActiveByTaskId(@Param("taskId") Long taskId);

    Optional<TaskDependency> findByTask_IdAndDependsOnTask_Id(Long taskId, Long dependsOnTaskId);

    boolean existsByTask_IdAndDependsOnTask_Id(Long taskId, Long dependsOnTaskId);
}
