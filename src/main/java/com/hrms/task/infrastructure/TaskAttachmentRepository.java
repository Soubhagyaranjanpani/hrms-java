package com.hrms.task.infrastructure;

import com.hrms.task.domain.TaskAttachment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TaskAttachmentRepository extends JpaRepository<TaskAttachment, Long> {
    List<TaskAttachment> findByTaskIdAndIsDeletedFalseOrderByCreatedAtDesc(Long taskId);
}
