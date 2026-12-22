package com.hrms.task.infrastructure;

import com.hrms.task.domain.TaskActivityLog;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface TaskActivityLogRepository extends JpaRepository<TaskActivityLog, Long> {
    List<TaskActivityLog> findByTaskIdOrderByCreatedAtDesc(Long taskId);
    List<TaskActivityLog> findByTaskIdInOrderByCreatedAtDesc(Collection<Long> taskIds, Pageable pageable);
    List<TaskActivityLog> findByTaskIdInOrderByCreatedAtDescIdDesc(Collection<Long> taskIds, Pageable pageable);
    List<TaskActivityLog> findAllByOrderByCreatedAtDesc(Pageable pageable);
    List<TaskActivityLog> findAllByOrderByCreatedAtDescIdDesc(Pageable pageable);
}
