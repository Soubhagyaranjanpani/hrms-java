package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.task.domain.Task;
import com.hrms.task.domain.TaskAssignment;
import com.hrms.task.domain.TaskStatus;
import com.hrms.task.infrastructure.TaskAssignmentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class TaskAssignmentSyncService {

    private final TaskAssignmentRepository assignmentRepo;

    public void syncSingleAssignee(Task task, Employee assignee, Employee actor) {
        if (task == null || task.getId() == null) return;
        if (assignee == null) {
            deactivateAll(task.getId());
            return;
        }
        syncMultipleAssignees(task, List.of(assignee), actor);
    }

    public void syncMultipleAssignees(Task task, List<Employee> assignees, Employee actor) {
        if (task == null || task.getId() == null) return;
        LocalDateTime now = LocalDateTime.now();
        List<TaskAssignment> existing = assignmentRepo.findByTask_IdAndIsActiveTrueOrderByIsPrimaryDescAssignedAtAsc(task.getId());

        List<Long> targetIds = assignees == null ? List.of() : assignees.stream()
                .filter(Objects::nonNull)
                .map(Employee::getId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();

        // Deactivate removed assignees
        for (TaskAssignment ta : existing) {
            if (ta.getAssignee() == null || !targetIds.contains(ta.getAssignee().getId())) {
                ta.setIsActive(false);
                ta.setIsPrimary(false);
                ta.setUnassignedAt(now);
                ta.setUpdatedAt(now);
                assignmentRepo.save(ta);
            }
        }

        if (assignees == null || assignees.isEmpty() || targetIds.isEmpty()) return;

        int count = targetIds.size();
        BigDecimal equalShare = new BigDecimal("100.00")
                .divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP);

        Long primaryId = targetIds.get(0);
        for (Employee emp : assignees) {
            if (emp == null || emp.getId() == null) continue;
            TaskAssignment ta = existing.stream()
                    .filter(a -> a.getAssignee() != null && a.getAssignee().getId().equals(emp.getId()))
                    .findFirst()
                    .orElseGet(() -> {
                        TaskAssignment created = new TaskAssignment();
                        created.setTask(task);
                        created.setAssignee(emp);
                        created.setAssignedAt(now);
                        created.setCreatedAt(now);
                        created.setApprovedProgress(0);
                        created.setReportedProgress(0);
                        created.setProgressPercent(0);
                        return created;
                    });
            ta.setIsActive(true);
            ta.setIsPrimary(emp.getId().equals(primaryId));
            ta.setAssignedBy(actor != null ? actor : task.getAssignedBy());
            ta.setAssignmentStatus(task.getStatus() != null ? task.getStatus().name() : "PENDING_APPROVAL");
            ta.setAllocationWeight(equalShare);
            ta.setUnassignedAt(null);
            ta.setUpdatedAt(now);
            assignmentRepo.save(ta);
        }
    }

    /**
     * Updates assignment status & terminal progress (e.g. task COMPLETED -> 100%, DRAFT/CANCELLED/REJECTED -> 0%)
     * without overwriting individual assignee progress during multi-assignee active execution.
     */
    public void syncStatusAndProgress(Task task) {
        if (task == null || task.getId() == null) return;
        LocalDateTime now = LocalDateTime.now();
        List<TaskAssignment> existing = assignmentRepo.findByTask_IdAndIsActiveTrueOrderByIsPrimaryDescAssignedAtAsc(task.getId());
        if (existing.isEmpty()) return;

        boolean singleAssignee = existing.size() == 1;
        for (TaskAssignment ta : existing) {
            if (task.getStatus() != null) {
                if (task.getAcceptedAt() != null && ta.getAcceptedAt() == null) {
                    ta.setAcceptedAt(task.getAcceptedAt());
                }
                if (task.getStatus() == TaskStatus.COMPLETED) {
                    ta.setAssignmentStatus(task.getStatus().name());
                    ta.setApprovedProgress(100);
                    ta.setReportedProgress(100);
                    ta.setProgressPercent(100);
                    if (ta.getCompletedAt() == null) {
                        ta.setCompletedAt(task.getCompletedAt() != null ? task.getCompletedAt() : now);
                    }
                } else if (task.getStatus() == TaskStatus.PENDING_APPROVAL
                        || task.getStatus() == TaskStatus.REJECTED
                        || task.getStatus() == TaskStatus.CANCELLED
                        || task.getStatus() == TaskStatus.DRAFT) {
                    ta.setAssignmentStatus(task.getStatus().name());
                    ta.setApprovedProgress(0);
                    ta.setReportedProgress(0);
                    ta.setProgressPercent(0);
                    ta.setCompletedAt(null);
                } else if (singleAssignee) {
                    ta.setAssignmentStatus(task.getStatus().name());
                    int app = task.getApprovedProgress() != null ? task.getApprovedProgress()
                            : (task.getProgress() != null ? task.getProgress() : 0);
                    int rep = task.getReportedProgress() != null ? task.getReportedProgress() : app;
                    ta.setApprovedProgress(app);
                    ta.setReportedProgress(rep);
                    ta.setProgressPercent(app);
                    ta.setCompletedAt(null);
                }
            }
            ta.setUpdatedAt(now);
            assignmentRepo.save(ta);
        }
    }

    public TaskAssignment updateAssigneeReportedProgress(Long taskId, Long employeeId, Integer reportedProgress) {
        if (taskId == null || employeeId == null) return null;
        TaskAssignment ta = assignmentRepo.findFirstByTask_IdAndAssignee_IdAndIsActiveTrueOrderByIsPrimaryDescIdAsc(taskId, employeeId).orElse(null);
        if (ta == null) return null;
        if (reportedProgress != null) {
            int clamped = Math.max(0, Math.min(100, reportedProgress));
            ta.setReportedProgress(clamped);
            ta.setUpdatedAt(LocalDateTime.now());
            return assignmentRepo.save(ta);
        }
        return ta;
    }

    public TaskAssignment updateAssigneeApprovedProgress(Long taskId, Long employeeId, Integer approvedProgress) {
        if (taskId == null || employeeId == null) return null;
        TaskAssignment ta = assignmentRepo.findFirstByTask_IdAndAssignee_IdAndIsActiveTrueOrderByIsPrimaryDescIdAsc(taskId, employeeId).orElse(null);
        if (ta == null) return null;
        if (approvedProgress != null) {
            int clamped = Math.max(0, Math.min(100, approvedProgress));
            ta.setApprovedProgress(clamped);
            ta.setProgressPercent(clamped);
            if (ta.getReportedProgress() == null || ta.getReportedProgress() < clamped) {
                ta.setReportedProgress(clamped);
            }
            ta.setUpdatedAt(LocalDateTime.now());
            return assignmentRepo.save(ta);
        }
        return ta;
    }

    /**
     * Rolls up active assignments' approved & reported progress into the task (weighted by allocationWeight).
     */
    public void rollupAssignmentsToTask(Task task) {
        if (task == null || task.getId() == null) return;
        List<TaskAssignment> active = assignmentRepo.findByTask_IdAndIsActiveTrueOrderByIsPrimaryDescAssignedAtAsc(task.getId());
        if (active.isEmpty()) return;

        double totalWeight = 0.0;
        double weightedApproved = 0.0;
        double weightedReported = 0.0;

        for (TaskAssignment ta : active) {
            double w = ta.getAllocationWeight() != null && ta.getAllocationWeight().doubleValue() > 0
                    ? ta.getAllocationWeight().doubleValue()
                    : 1.0;
            int app = ta.getApprovedProgress() != null ? ta.getApprovedProgress()
                    : (ta.getProgressPercent() != null ? ta.getProgressPercent() : 0);
            int rep = ta.getReportedProgress() != null ? ta.getReportedProgress() : app;
            totalWeight += w;
            weightedApproved += w * app;
            weightedReported += w * rep;
        }

        if (totalWeight > 0) {
            int appPct = Math.max(0, Math.min(100, (int) Math.round(weightedApproved / totalWeight)));
            int repPct = Math.max(0, Math.min(100, (int) Math.round(weightedReported / totalWeight)));
            task.setApprovedProgress(appPct);
            task.setProgress(appPct);
            task.setReportedProgress(Math.max(appPct, repPct));
        }
    }

    public TaskAssignment markAssigneeStatus(Long taskId, Long employeeId, String status, Integer approvedProgress, LocalDateTime now) {
        if (taskId == null || employeeId == null) return null;
        List<TaskAssignment> activeForEmp = assignmentRepo.findByTask_IdAndIsActiveTrueOrderByIsPrimaryDescAssignedAtAsc(taskId)
                .stream()
                .filter(a -> a.getAssignee() != null && employeeId.equals(a.getAssignee().getId()))
                .toList();
        if (activeForEmp.isEmpty()) return null;
        LocalDateTime ts = now != null ? now : LocalDateTime.now();
        TaskAssignment primary = null;
        for (TaskAssignment ta : activeForEmp) {
            if (status != null) {
                ta.setAssignmentStatus(status);
                if ("COMPLETED".equals(status)) {
                    ta.setApprovedProgress(100);
                    ta.setReportedProgress(100);
                    ta.setProgressPercent(100);
                    if (ta.getCompletedAt() == null) ta.setCompletedAt(ts);
                } else {
                    ta.setCompletedAt(null);
                }
            }
            if (approvedProgress != null) {
                int clamped = Math.max(0, Math.min(100, approvedProgress));
                ta.setApprovedProgress(clamped);
                ta.setProgressPercent(clamped);
            }
            ta.setUpdatedAt(ts);
            TaskAssignment saved = assignmentRepo.save(ta);
            if (primary == null) primary = saved;
        }
        return primary;
    }

    public boolean areAllActiveAssignmentsCompleted(Long taskId) {
        if (taskId == null) return true;
        List<TaskAssignment> active = assignmentRepo.findByTask_IdAndIsActiveTrueOrderByIsPrimaryDescAssignedAtAsc(taskId);
        if (active == null || active.isEmpty()) return true;
        return active.stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        ta -> ta.getAssignee() != null && ta.getAssignee().getId() != null ? ta.getAssignee().getId() : -ta.getId()))
                .values().stream()
                .allMatch(group -> group.stream().anyMatch(ta -> "COMPLETED".equalsIgnoreCase(ta.getAssignmentStatus())));
    }

    public boolean areAllActiveAssignmentsSubmittedOrCompleted(Long taskId) {
        if (taskId == null) return true;
        List<TaskAssignment> active = assignmentRepo.findByTask_IdAndIsActiveTrueOrderByIsPrimaryDescAssignedAtAsc(taskId);
        if (active == null || active.isEmpty()) return true;
        return active.stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        ta -> ta.getAssignee() != null && ta.getAssignee().getId() != null ? ta.getAssignee().getId() : -ta.getId()))
                .values().stream()
                .allMatch(group -> group.stream().anyMatch(ta ->
                        "COMPLETED".equalsIgnoreCase(ta.getAssignmentStatus())
                                || "IN_REVIEW".equalsIgnoreCase(ta.getAssignmentStatus())));
    }

    public void deactivateAll(Long taskId) {
        if (taskId == null) return;
        LocalDateTime now = LocalDateTime.now();
        List<TaskAssignment> existing = assignmentRepo.findByTask_IdAndIsActiveTrueOrderByIsPrimaryDescAssignedAtAsc(taskId);
        for (TaskAssignment ta : existing) {
            ta.setIsActive(false);
            ta.setIsPrimary(false);
            ta.setUnassignedAt(now);
            ta.setUpdatedAt(now);
            assignmentRepo.save(ta);
        }
    }
}
