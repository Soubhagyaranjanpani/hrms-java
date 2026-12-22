package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.task.domain.Task;
import com.hrms.task.domain.TaskNotification;
import com.hrms.task.infrastructure.TaskNotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class TaskNotificationService {

    private final TaskNotificationRepository notificationRepo;

    public void notify(Task task,
                       Employee recipient,
                       Employee triggeredBy,
                       String notificationType,
                       String title,
                       String message) {
        if (task == null || task.getId() == null || recipient == null || recipient.getId() == null) {
            return;
        }
        if (triggeredBy != null && recipient.getId().equals(triggeredBy.getId())) {
            return; // do not notify actor of their own action
        }
        if (Boolean.TRUE.equals(recipient.getIsDeleted()) || Boolean.FALSE.equals(recipient.getIsActive())) {
            return;
        }
        // Avoid duplicate unread notification of same type for same task & recipient
        if (notificationRepo.existsByTaskIdAndRecipientIdAndNotificationTypeAndIsReadFalse(
                task.getId(), recipient.getId(), notificationType)) {
            return;
        }

        TaskNotification n = new TaskNotification();
        n.setTaskId(task.getId());
        n.setRecipientId(recipient.getId());
        n.setTriggeredById(triggeredBy != null ? triggeredBy.getId() : null);
        n.setNotificationType(notificationType);
        n.setTitle(title);
        n.setMessage(message);
        n.setIsRead(false);
        n.setCreatedAt(LocalDateTime.now());
        notificationRepo.save(n);
    }
}
