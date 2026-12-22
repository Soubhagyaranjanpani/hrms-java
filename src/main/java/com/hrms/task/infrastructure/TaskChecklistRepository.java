package com.hrms.task.infrastructure;

import com.hrms.task.domain.TaskChecklist;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TaskChecklistRepository extends JpaRepository<TaskChecklist, Long> {
    List<TaskChecklist> findByTaskIdOrderByPositionAscIdAsc(Long taskId);
}
