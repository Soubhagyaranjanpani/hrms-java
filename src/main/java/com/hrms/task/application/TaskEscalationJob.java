package com.hrms.task.application;

import com.hrms.task.domain.Task;
import com.hrms.task.domain.TaskEscalation;
import com.hrms.task.infrastructure.TaskEscalationRepository;
import com.hrms.task.infrastructure.TaskRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class TaskEscalationJob {

    private final TaskRepository taskRepo;
    private final TaskEscalationRepository escalationRepo;

    // runs every hour
    @Scheduled(cron = "0 0 * * * *")
    @Transactional
    public void run() {

        List<Task> overdueTasks = taskRepo.findOverdueTasks();
        if (overdueTasks.isEmpty()) {
            return;
        }

        Set<Long> alreadyPendingTaskIds = escalationRepo.findTaskIdsByStatus("PENDING");
        LocalDateTime now = LocalDateTime.now();
        List<TaskEscalation> toCreate = new ArrayList<>();

        for (Task t : overdueTasks) {
            if (t.getId() == null || alreadyPendingTaskIds.contains(t.getId())) {
                continue;
            }
            TaskEscalation escalation = new TaskEscalation();
            escalation.setTask(t);
            escalation.setLevel(1);
            escalation.setEscalatedTo(t.getAssignedBy()); // escalate to manager (creator)
            escalation.setTriggeredAt(now);
            escalation.setStatus("PENDING");
            toCreate.add(escalation);
        }

        if (!toCreate.isEmpty()) {
            escalationRepo.saveAll(toCreate);
        }
        log.info("Escalation job complete — {} overdue tasks checked, {} new escalations created",
                overdueTasks.size(), toCreate.size());
    }
}