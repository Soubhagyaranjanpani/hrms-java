package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.task.domain.SubmissionStatus;
import com.hrms.task.domain.Task;
import com.hrms.task.domain.TaskStatus;
import com.hrms.task.domain.TaskSubmission;
import com.hrms.task.dto.TaskResponse;
import com.hrms.task.dto.TaskUpdateStatusRequest;
import com.hrms.task.dto.TaskWorkflowActionRequest;
import com.hrms.task.infrastructure.TaskRepository;
import com.hrms.task.infrastructure.TaskSubmissionRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class UpdateTaskStatusUseCase {

    private final TaskRepository taskRepo;
    private final AccessScopeService scope;
    private final CreateTaskUseCase createTaskUseCase;
    private final TaskAssignmentSyncService assignmentSync;
    private final TaskActivityService activityService;
    private final TaskNotificationService notificationService;
    private final TaskPerformanceService performanceService;
    private final AddTaskDependencyUseCase dependencyUseCase;
    private final TaskSubmissionRepository submissionRepo;

    public UpdateTaskStatusUseCase(TaskRepository taskRepo, AccessScopeService scope) {
        this(taskRepo, scope, null, null, null, null, null, null, null);
    }

    public UpdateTaskStatusUseCase(
            TaskRepository taskRepo,
            AccessScopeService scope,
            CreateTaskUseCase createTaskUseCase,
            TaskAssignmentSyncService assignmentSync,
            TaskActivityService activityService,
            TaskNotificationService notificationService) {
        this(taskRepo, scope, createTaskUseCase, assignmentSync, activityService, notificationService, null, null, null);
    }

    @Autowired
    public UpdateTaskStatusUseCase(
            TaskRepository taskRepo,
            AccessScopeService scope,
            CreateTaskUseCase createTaskUseCase,
            TaskAssignmentSyncService assignmentSync,
            TaskActivityService activityService,
            TaskNotificationService notificationService,
            TaskPerformanceService performanceService,
            AddTaskDependencyUseCase dependencyUseCase,
            TaskSubmissionRepository submissionRepo) {
        this.taskRepo = taskRepo;
        this.scope = scope;
        this.createTaskUseCase = createTaskUseCase;
        this.assignmentSync = assignmentSync;
        this.activityService = activityService;
        this.notificationService = notificationService;
        this.performanceService = performanceService;
        this.dependencyUseCase = dependencyUseCase;
        this.submissionRepo = submissionRepo;
    }

    @Transactional
    public String execute(TaskUpdateStatusRequest req, String userEmail) {
        if (req == null || req.getTaskId() == null) {
            throw scope.badRequest("taskId is required");
        }
        TaskStatus newStatus = TaskStatus.fromString(req.getStatus());
        TaskResponse updated = transition(req.getTaskId(), newStatus, req.getProgress(), null, userEmail,
                newStatus == TaskStatus.COMPLETED || newStatus == TaskStatus.CANCELLED);
        return "Task status updated to " + TaskStatus.fromString(updated.getStatus()).getDisplayName();
    }

    @Transactional
    public TaskResponse accept(Long taskId, String userEmail) {
        return transition(taskId, TaskStatus.IN_PROGRESS, null, null, userEmail, false);
    }

    @Transactional
    public TaskResponse submitForReview(Long taskId, TaskWorkflowActionRequest req, String userEmail) {
        Integer progress = req != null ? req.getProgress() : null;
        return transition(taskId, TaskStatus.IN_REVIEW, progress,
                req != null ? req.getComment() : null, userEmail, false);
    }

    @Transactional
    public TaskResponse approve(Long taskId, TaskWorkflowActionRequest req, String userEmail) {
        return transition(taskId, TaskStatus.COMPLETED, 100,
                req != null ? req.getComment() : null, userEmail, true);
    }

    @Transactional
    public TaskResponse reopen(Long taskId, TaskWorkflowActionRequest req, String userEmail) {
        String reason = req != null ? (StringUtils.hasText(req.getReason()) ? req.getReason() : req.getComment()) : null;
        return transition(taskId, TaskStatus.IN_PROGRESS, null, reason, userEmail, true);
    }

    @Transactional
    public TaskResponse cancel(Long taskId, TaskWorkflowActionRequest req, String userEmail) {
        String reason = req != null ? (StringUtils.hasText(req.getReason()) ? req.getReason() : req.getComment()) : null;
        if (!StringUtils.hasText(reason)) {
            throw scope.badRequest("A reason is required when cancelling a task");
        }
        return transition(taskId, TaskStatus.CANCELLED, 0, reason, userEmail, true);
    }

    @Transactional
    public TaskResponse requestChanges(Long taskId, TaskWorkflowActionRequest req, String userEmail) {
        String reason = req != null ? (StringUtils.hasText(req.getReason()) ? req.getReason() : req.getComment()) : null;
        if (!StringUtils.hasText(reason)) {
            throw scope.badRequest("A reason is required when requesting changes");
        }
        return transition(taskId, TaskStatus.CHANGE_REQUESTED, null, reason, userEmail, true);
    }

    @Transactional
    public TaskResponse reject(Long taskId, TaskWorkflowActionRequest req, String userEmail) {
        String reason = req != null ? (StringUtils.hasText(req.getReason()) ? req.getReason() : req.getComment()) : null;
        if (!StringUtils.hasText(reason)) {
            throw scope.badRequest("A reason is required when rejecting a task");
        }
        return transition(taskId, TaskStatus.REJECTED, null, reason, userEmail, false);
    }

    private TaskResponse transition(Long taskId,
                                    TaskStatus newStatus,
                                    Integer requestedProgress,
                                    String reasonOrComment,
                                    String userEmail,
                                    boolean requireReviewer) {
        Task task = taskRepo.findById(taskId)
                .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found with ID: " + taskId));

        Employee user = scope.currentUser(userEmail);
        scope.assertNotHrReadOnly(user);

        boolean reviewer = scope.canReviewTask(user, task);
        boolean assignee = scope.isAssignedToTask(user, task);

        if (!reviewer && !assignee) {
            throw scope.forbidden("You are not allowed to change this task");
        }

        if (requireReviewer && !reviewer) {
            throw scope.forbidden("Only an authorized reviewer can perform this action");
        }

        TaskStatus currentStatus = task.getStatus() != null ? task.getStatus() : TaskStatus.PENDING_APPROVAL;

        if (!reviewer) {
            if (newStatus == TaskStatus.COMPLETED || newStatus == TaskStatus.CANCELLED) {
                throw scope.forbidden("Employees cannot mark a task " + newStatus.getDisplayName() + " directly.");
            }
            if (currentStatus == TaskStatus.COMPLETED) {
                throw scope.forbidden("Only an authorized manager or admin can reopen a completed task.");
            }
            boolean allowedAssigneeTransition =
                    (currentStatus == TaskStatus.PENDING_APPROVAL
                            && (newStatus == TaskStatus.IN_PROGRESS || newStatus == TaskStatus.REJECTED))
                    || ((currentStatus == TaskStatus.IN_PROGRESS || currentStatus == TaskStatus.CHANGE_REQUESTED)
                            && newStatus == TaskStatus.IN_REVIEW)
                    || (currentStatus == TaskStatus.CHANGE_REQUESTED && newStatus == TaskStatus.IN_PROGRESS);
            if (!allowedAssigneeTransition) {
                throw scope.forbidden("You are not permitted to move this task to " + newStatus.getDisplayName());
            }
        }

        if (currentStatus == newStatus) {
            throw scope.conflict("Task is already in " + newStatus.getDisplayName());
        }

        if (!currentStatus.canTransitionTo(newStatus)) {
            throw scope.conflict(String.format("Invalid status transition from %s to %s",
                    currentStatus.getDisplayName(), newStatus.getDisplayName()));
        }

        if (newStatus == TaskStatus.IN_PROGRESS && currentStatus == TaskStatus.PENDING_APPROVAL && dependencyUseCase != null) {
            dependencyUseCase.assertNoIncompleteBlockingDependencies(task.getId());
        }

        if (newStatus == TaskStatus.COMPLETED) {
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
        task.setStatus(newStatus);
        task.setIsDraft(newStatus == TaskStatus.DRAFT);

        if (requestedProgress != null) {
            if (requestedProgress < 0 || requestedProgress > 100) {
                throw scope.badRequest("Progress must be between 0 and 100");
            }
            if (newStatus == TaskStatus.IN_REVIEW) {
                // Employee-reported progress updates reportedProgress ONLY; approvedProgress stays at prior approved level until manager approves
                task.setReportedProgress(requestedProgress);
            } else if (reviewer && newStatus == TaskStatus.COMPLETED) {
                task.setApprovedProgress(100);
                task.setReportedProgress(100);
                task.setProgress(100);
            } else if (reviewer) {
                task.setApprovedProgress(requestedProgress);
                task.setProgress(requestedProgress);
                task.setReportedProgress(Math.max(requestedProgress,
                        task.getReportedProgress() != null ? task.getReportedProgress() : 0));
            }
        }

        if (newStatus == TaskStatus.IN_PROGRESS && currentStatus == TaskStatus.COMPLETED) {
            // Reopening a completed task
            task.setReopenedCount((task.getReopenedCount() != null ? task.getReopenedCount() : 0) + 1);
            task.setLastReopenedAt(now);
            task.setCompletedAt(null);
            task.setCompletedLate(false);
            int restoredApproved = resolveLatestApprovedProgress(task);
            task.setApprovedProgress(restoredApproved);
            task.setProgress(restoredApproved);
        } else if (newStatus == TaskStatus.IN_PROGRESS && task.getAcceptedAt() == null) {
            task.setAcceptedAt(now);
        } else if (newStatus == TaskStatus.IN_REVIEW) {
            task.setSubmittedAt(now);
            if (requestedProgress == null) {
                task.setReportedProgress(100);
            }
        } else if (newStatus == TaskStatus.COMPLETED) {
            task.setApprovedProgress(100);
            task.setReportedProgress(100);
            task.setProgress(100);
            task.setCompletedAt(now);
            task.setCompletedLate(task.getDueDate() != null && now.isAfter(task.getDueDate()));
        } else if (newStatus == TaskStatus.PENDING_APPROVAL || newStatus == TaskStatus.REJECTED || newStatus == TaskStatus.CANCELLED) {
            task.setProgress(0);
            task.setApprovedProgress(0);
            task.setReportedProgress(0);
            if (newStatus == TaskStatus.CANCELLED) {
                task.setCancelledAt(now);
                task.setCancelReason(StringUtils.hasText(reasonOrComment) ? reasonOrComment.trim() : null);
            }
        }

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
            String actionType = switch (newStatus) {
                case COMPLETED -> "TASK_COMPLETED";
                case CHANGE_REQUESTED -> "CHANGES_REQUESTED";
                case CANCELLED -> "TASK_CANCELLED";
                case IN_PROGRESS -> currentStatus == TaskStatus.COMPLETED ? "TASK_REOPENED" : "STATUS_CHANGED";
                default -> "STATUS_CHANGED";
            };
            String desc = "Status changed from " + currentStatus.getDisplayName() + " to " + newStatus.getDisplayName()
                    + (StringUtils.hasText(reasonOrComment) ? (" — " + reasonOrComment.trim()) : "");
            activityService.log(saved, user, actionType, "status",
                    currentStatus.name(), newStatus.name(), desc);
        }

        if (notificationService != null) {
            if (newStatus == TaskStatus.IN_REVIEW && saved.getAssignedBy() != null) {
                notificationService.notify(saved, saved.getAssignedBy(), user, "REVIEW_REQUESTED",
                        "Task Submitted for Review",
                        user.getFullName() + " submitted \"" + saved.getTitle() + "\" for review");
            } else if (newStatus == TaskStatus.COMPLETED && saved.getAssignedTo() != null) {
                notificationService.notify(saved, saved.getAssignedTo(), user, "TASK_APPROVED",
                        "Task Approved",
                        user.getFullName() + " approved \"" + saved.getTitle() + "\"");
            } else if (newStatus == TaskStatus.CHANGE_REQUESTED && saved.getAssignedTo() != null) {
                notificationService.notify(saved, saved.getAssignedTo(), user, "CHANGES_REQUESTED",
                        "Changes Requested",
                        user.getFullName() + " requested changes on \"" + saved.getTitle() + "\"");
            } else if (newStatus == TaskStatus.IN_PROGRESS && currentStatus == TaskStatus.COMPLETED && saved.getAssignedTo() != null) {
                notificationService.notify(saved, saved.getAssignedTo(), user, "TASK_REOPENED",
                        "Task Reopened",
                        user.getFullName() + " reopened \"" + saved.getTitle() + "\"");
            } else if (newStatus == TaskStatus.IN_PROGRESS && currentStatus == TaskStatus.PENDING_APPROVAL
                    && saved.getAssignedBy() != null) {
                notificationService.notify(saved, saved.getAssignedBy(), user, "TASK_ACCEPTED",
                        "Task Accepted",
                        user.getFullName() + " accepted \"" + saved.getTitle() + "\"");
            }
        }

        return createTaskUseCase != null ? createTaskUseCase.mapToResponse(saved) : buildFallbackResponse(saved);
    }

    private int resolveLatestApprovedProgress(Task task) {
        if (submissionRepo == null || task == null) return 0;
        List<TaskSubmission> subs = submissionRepo.findByTaskOrderBySubmittedAtDesc(task);
        return subs.stream()
                .filter(s -> s.getStatus() == SubmissionStatus.APPROVED)
                .filter(s -> !Boolean.TRUE.equals(s.getFinalSubmission()))
                .map(s -> s.getApprovedProgressSnapshot() != null ? s.getApprovedProgressSnapshot() : s.getProgressPercent())
                .filter(java.util.Objects::nonNull)
                .findFirst()
                .map(p -> Math.min(99, Math.max(0, p)))
                .orElse(0);
    }

    private TaskResponse buildFallbackResponse(Task t) {
        TaskResponse r = new TaskResponse();
        r.setId(t.getId());
        r.setStatus(t.getStatus() != null ? t.getStatus().name() : null);
        r.setLifecycleState(t.getStatus() != null ? t.getStatus().getLifecycleState() : null);
        r.setProgress(t.getApprovedProgress() != null ? t.getApprovedProgress() : t.getProgress());
        r.setApprovedProgress(t.getApprovedProgress());
        r.setReportedProgress(t.getReportedProgress());
        return r;
    }
}
