package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.task.domain.Task;
import com.hrms.task.domain.TaskActivityLog;
import com.hrms.task.infrastructure.TaskActivityLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TaskActivityService {

    private final TaskActivityLogRepository activityRepo;

    public void log(Task task,
                    Employee actor,
                    String actionType,
                    String fieldName,
                    String oldValue,
                    String newValue,
                    String description) {
        if (task == null || task.getId() == null) return;
        TaskActivityLog log = new TaskActivityLog();
        log.setTaskId(task.getId());
        if (actor != null) {
            log.setActorId(actor.getId());
            log.setActorName(actor.getFullName());
        }
        log.setAction(actionType);
        log.setActionType(actionType);
        log.setFieldName(fieldName);
        log.setOldValue(truncate(oldValue, 255));
        log.setNewValue(truncate(newValue, 255));
        log.setDescription(truncate(description, 255));
        log.setRequestId(UUID.randomUUID().toString());
        log.setCreatedAt(LocalDateTime.now());
        activityRepo.save(log);
    }

    private String truncate(String val, int max) {
        if (val == null) return null;
        return val.length() <= max ? val : val.substring(0, max - 3) + "...";
    }
}
