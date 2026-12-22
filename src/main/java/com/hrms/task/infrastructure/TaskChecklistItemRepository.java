package com.hrms.task.infrastructure;

import com.hrms.task.domain.TaskChecklistItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface TaskChecklistItemRepository extends JpaRepository<TaskChecklistItem, Long> {
    List<TaskChecklistItem> findByChecklistIdInOrderByPositionAscIdAsc(Collection<Long> checklistIds);
    List<TaskChecklistItem> findByChecklistIdOrderByPositionAscIdAsc(Long checklistId);
}
