package com.hrms.task.infrastructure;

import com.hrms.task.domain.TaskNotification;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TaskNotificationRepository extends JpaRepository<TaskNotification, Long> {
    List<TaskNotification> findByRecipientIdOrderByCreatedAtDesc(Long recipientId, Pageable pageable);
    long countByRecipientIdAndIsReadFalse(Long recipientId);
    List<TaskNotification> findByRecipientIdAndIsReadFalse(Long recipientId);
    boolean existsByTaskIdAndRecipientIdAndNotificationTypeAndIsReadFalse(Long taskId, Long recipientId, String notificationType);
}
