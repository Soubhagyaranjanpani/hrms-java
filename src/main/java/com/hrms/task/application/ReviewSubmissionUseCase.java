package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.task.domain.*;
import com.hrms.task.dto.ReviewSubmissionRequest;
import com.hrms.task.dto.SubmissionResponse;
import com.hrms.task.infrastructure.TaskRepository;
import com.hrms.task.infrastructure.TaskSubmissionRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/** Manager / assigner / Admin approves or returns a submission. HR is strictly read-only. */
@Service
public class ReviewSubmissionUseCase {

    private final TaskSubmissionRepository submissionRepo;
    private final TaskRepository taskRepo;
    private final AccessScopeService scope;
    private final GetTaskSubmissionsUseCase mapper;
    private final CreateTaskUseCase createTaskUseCase;
    private final TaskAssignmentSyncService assignmentSync;
    private final TaskActivityService activityService;
    private final TaskNotificationService notificationService;
    private final TaskPerformanceService performanceService;
    private final AddTaskDependencyUseCase dependencyUseCase;

    public ReviewSubmissionUseCase(
            TaskSubmissionRepository submissionRepo,
            TaskRepository taskRepo,
            AccessScopeService scope,
            GetTaskSubmissionsUseCase mapper,
            CreateTaskUseCase createTaskUseCase,
            TaskAssignmentSyncService assignmentSync,
            TaskActivityService activityService,
            TaskNotificationService notificationService) {
        this(submissionRepo, taskRepo, scope, mapper, createTaskUseCase,
                assignmentSync, activityService, notificationService, null, null);
    }

    @Autowired
    public ReviewSubmissionUseCase(
            TaskSubmissionRepository submissionRepo,
            TaskRepository taskRepo,
            AccessScopeService scope,
            GetTaskSubmissionsUseCase mapper,
            CreateTaskUseCase createTaskUseCase,
            TaskAssignmentSyncService assignmentSync,
            TaskActivityService activityService,
            TaskNotificationService notificationService,
            TaskPerformanceService performanceService,
            AddTaskDependencyUseCase dependencyUseCase) {
        this.submissionRepo = submissionRepo;
        this.taskRepo = taskRepo;
        this.scope = scope;
        this.mapper = mapper;
        this.createTaskUseCase = createTaskUseCase;
        this.assignmentSync = assignmentSync;
        this.activityService = activityService;
        this.notificationService = notificationService;
        this.performanceService = performanceService;
        this.dependencyUseCase = dependencyUseCase;
    }

    @Transactional
    public SubmissionResponse execute(Long submissionId, ReviewSubmissionRequest req, String email) {
        TaskSubmission s = submissionRepo.findByIdForUpdate(submissionId)
                .orElseGet(() -> submissionRepo.findById(submissionId)
                        .orElseThrow(() -> scope.badRequest("Submission not found: " + submissionId)));
        Task task = s.getTask();
        Employee reviewer = scope.currentUser(email);

        scope.assertCanWriteTasks(reviewer);
        if (!scope.canReviewTask(reviewer, task))
            throw scope.forbidden("You are not allowed to review this submission");
        if (s.getStatus() != SubmissionStatus.SUBMITTED)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Submission already " + s.getStatus());
        if (req.getApproved() == null)
            throw scope.badRequest("'approved' is required");

        // Prevent reviewing an outdated daily revision when a newer one exists
        if (!Boolean.TRUE.equals(s.getFinalSubmission()) && s.getSubmittedBy() != null) {
            LocalDate wd = s.getWorkDate() != null ? s.getWorkDate() : s.getSubmissionDate();
            if (wd != null) {
                List<TaskSubmission> sameDay = submissionRepo.findDailyReportsForEmployeeAndDate(
                        task.getId(), s.getSubmittedBy().getId(), wd);
                if (!sameDay.isEmpty() && !sameDay.get(0).getId().equals(s.getId())) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "Cannot review an outdated revision. Review the latest revision instead.");
                }
            }
        }

        boolean approve = req.getApproved();
        if (!approve && !StringUtils.hasText(req.getComment()))
            throw scope.badRequest("Comment is required when rejecting");

        if (approve && Boolean.TRUE.equals(s.getFinalSubmission()) && task.getStatus() == TaskStatus.IN_REVIEW) {
            long incompleteSubtasks = taskRepo.countIncompleteSubtasks(task.getId(), TaskStatus.COMPLETED);
            if (incompleteSubtasks > 0) {
                throw scope.conflict("You cannot complete this task while "
                        + incompleteSubtasks + " mandatory subtask(s) are pending.");
            }
            if (dependencyUseCase != null) {
                dependencyUseCase.assertNoIncompleteBlockingDependencies(task.getId());
            }
        }

        LocalDateTime now = LocalDateTime.now();
        s.setStatus(approve ? SubmissionStatus.APPROVED : SubmissionStatus.REJECTED);
        s.setReviewedBy(reviewer);
        s.setReviewComment(req.getComment());
        applyQualityFromRequestOrComment(s, req);
        s.setReviewedAt(now);
        s.setUpdatedAt(now);

        List<TaskSubmission> all = submissionRepo.findByTaskOrderBySubmittedAtDesc(task);
        task.setActualHours((int) Math.round(computeDeduplicatedHours(all)));

        if (Boolean.TRUE.equals(s.getFinalSubmission())
                && (task.getStatus() == TaskStatus.IN_REVIEW || task.getStatus() == TaskStatus.IN_PROGRESS)) {
            if (approve) {
                if (assignmentSync != null && s.getSubmittedBy() != null) {
                    assignmentSync.markAssigneeStatus(task.getId(), s.getSubmittedBy().getId(), "COMPLETED", 100, now);
                }
                boolean allDone = assignmentSync == null || assignmentSync.areAllActiveAssignmentsCompleted(task.getId());
                if (allDone) {
                    task.setStatus(TaskStatus.COMPLETED);
                    task.setApprovedProgress(100);
                    task.setReportedProgress(100);
                    task.setProgress(100);
                    task.setCompletedAt(now);
                    task.setActualCompletionDate(now);
                    LocalDateTime effDue = task.getEffectiveDueDate() != null ? task.getEffectiveDueDate() : task.getDueDate();
                    task.setCompletedLate(effDue != null && now.isAfter(effDue));
                } else if (assignmentSync != null) {
                    assignmentSync.rollupAssignmentsToTask(task);
                    task.setStatus(TaskStatus.IN_PROGRESS);
                }
                s.setApprovedProgressSnapshot(100);
            } else {
                if (assignmentSync != null && s.getSubmittedBy() != null) {
                    assignmentSync.markAssigneeStatus(task.getId(), s.getSubmittedBy().getId(), "CHANGE_REQUESTED", null, now);
                }
                task.setStatus(TaskStatus.CHANGE_REQUESTED);
            }
        } else if (approve) {
            int subPct = s.getProgressPercent() != null ? s.getProgressPercent() : 0;
            int approvedPct = Boolean.TRUE.equals(s.getFinalSubmission()) ? Math.min(100, subPct) : Math.min(99, subPct);
            int curApproved = task.getApprovedProgress() != null ? task.getApprovedProgress()
                    : (task.getProgress() != null ? task.getProgress() : 0);
            int nextApproved = Math.max(curApproved, approvedPct);
            s.setApprovedProgressSnapshot(nextApproved);

            if (assignmentSync != null && s.getSubmittedBy() != null) {
                assignmentSync.updateAssigneeApprovedProgress(task.getId(), s.getSubmittedBy().getId(), nextApproved);
                assignmentSync.rollupAssignmentsToTask(task);
            }
            if (task.getApprovedProgress() == null || task.getApprovedProgress() < nextApproved) {
                task.setApprovedProgress(nextApproved);
                task.setProgress(nextApproved);
            }
            if (task.getReportedProgress() == null || task.getReportedProgress() < nextApproved) {
                task.setReportedProgress(nextApproved);
            }
        }

        if (!approve) {
            // Keep prior approvedProgress intact! Recalculate only reportedProgress from remaining non-rejected submissions.
            int curApproved = task.getApprovedProgress() != null ? task.getApprovedProgress() : 0;
            int maxReported = all.stream()
                    .filter(x -> !Boolean.TRUE.equals(x.getIsDraft()))
                    .filter(x -> x.getStatus() != SubmissionStatus.REJECTED)
                    .map(TaskSubmission::getProgressPercent)
                    .filter(Objects::nonNull)
                    .max(Integer::compare)
                    .orElse(curApproved);
            task.setReportedProgress(Math.max(curApproved, maxReported));
        }

        submissionRepo.save(s);
        task.setUpdatedAt(now);
        Task saved = taskRepo.save(task);

        if (assignmentSync != null) {
            assignmentSync.syncStatusAndProgress(saved);
        }
        if (saved.getParentTask() != null && createTaskUseCase != null) {
            createTaskUseCase.recalculateParentProgress(saved.getParentTask());
        }
        if (performanceService != null) {
            performanceService.recalculateForTask(saved);
        }
        if (activityService != null) {
            activityService.log(saved, reviewer,
                    approve ? "REVIEW_APPROVED" : "CHANGES_REQUESTED",
                    "submission",
                    "SUBMITTED",
                    approve ? "APPROVED" : "REJECTED",
                    (approve ? "Approved" : "Returned") + " submission by " + reviewer.getFullName()
                            + (StringUtils.hasText(req.getComment()) ? (": " + req.getComment().trim()) : ""));
        }
        if (notificationService != null && s.getSubmittedBy() != null) {
            notificationService.notify(saved, s.getSubmittedBy(), reviewer,
                    approve ? "SUBMISSION_APPROVED" : "CHANGES_REQUESTED",
                    approve ? "Submission Approved" : "Changes Requested",
                    reviewer.getFullName() + (approve ? " approved " : " requested changes on ")
                            + "your submission for \"" + saved.getTitle() + "\"");
        }

        return mapper.map(s, reviewer);
    }

    private void applyQualityFromRequestOrComment(TaskSubmission s, ReviewSubmissionRequest req) {
        String r = StringUtils.hasText(req.getRating()) ? req.getRating().trim().toUpperCase(Locale.ROOT) : null;
        Integer score = req.getRatingScore();
        if (r == null && score == null && StringUtils.hasText(req.getComment())) {
            String upper = req.getComment().trim().toUpperCase(Locale.ROOT);
            if (upper.startsWith("[RATING:HIGH]")) { r = "HIGH"; score = 3; }
            else if (upper.startsWith("[RATING:MEDIUM]")) { r = "MEDIUM"; score = 2; }
            else if (upper.startsWith("[RATING:LOW]")) { r = "LOW"; score = 1; }
        } else if (score == null && r != null) {
            score = switch (r) {
                case "HIGH" -> 3;
                case "MEDIUM" -> 2;
                case "LOW" -> 1;
                default -> null;
            };
        } else if (r == null && score != null) {
            r = switch (score) {
                case 3 -> "HIGH";
                case 2 -> "MEDIUM";
                case 1 -> "LOW";
                default -> null;
            };
        }
        s.setQualityRating(r);
        s.setQualityScore(score);
    }

    private double computeDeduplicatedHours(List<TaskSubmission> list) {
        if (list == null || list.isEmpty()) return 0.0;
        Map<String, TaskSubmission> latestDaily = new HashMap<>();
        double finalHours = 0.0;
        for (TaskSubmission item : list) {
            if (Boolean.TRUE.equals(item.getIsDraft()) || item.getStatus() == SubmissionStatus.REJECTED) continue;
            if (Boolean.TRUE.equals(item.getFinalSubmission())) {
                if (item.getHoursSpent() != null && item.getHoursSpent() > 0) finalHours += item.getHoursSpent();
                continue;
            }
            Long empId = item.getSubmittedBy() != null ? item.getSubmittedBy().getId() : 0L;
            LocalDate d = item.getWorkDate() != null ? item.getWorkDate() : item.getSubmissionDate();
            String key = empId + "#" + (d != null ? d : "NA");
            TaskSubmission prev = latestDaily.get(key);
            int rev = item.getRevisionNo() != null ? item.getRevisionNo() : 1;
            int prevRev = prev != null && prev.getRevisionNo() != null ? prev.getRevisionNo() : 0;
            if (prev == null || rev > prevRev) {
                latestDaily.put(key, item);
            }
        }
        double dailyHours = latestDaily.values().stream()
                .map(TaskSubmission::getHoursSpent)
                .filter(Objects::nonNull)
                .mapToDouble(Double::doubleValue)
                .sum();
        return dailyHours + finalHours;
    }
}
