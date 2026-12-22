package com.hrms.task.infrastructure;

import com.hrms.task.domain.Task;
import com.hrms.task.domain.TaskComment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface TaskCommentRepository extends JpaRepository<TaskComment, Long> {
    List<TaskComment> findByTask_Id(Long taskId);
    List<TaskComment> findByTaskOrderByCreatedAtAsc(Task task);

    @Query("SELECT c FROM TaskComment c WHERE c.task = :task AND (c.isDeleted = false OR c.isDeleted IS NULL) ORDER BY c.createdAt ASC")
    List<TaskComment> findActiveByTaskOrderByCreatedAtAsc(@Param("task") Task task);

    @Query("SELECT c.task.id, COUNT(c) FROM TaskComment c WHERE c.task.id IN :taskIds AND (c.isDeleted = false OR c.isDeleted IS NULL) GROUP BY c.task.id")
    List<Object[]> countActiveByTaskIds(@Param("taskIds") Collection<Long> taskIds);
}
