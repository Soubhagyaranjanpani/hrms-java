package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.task.domain.*;
import com.hrms.task.dto.SubmissionResponse;
import com.hrms.task.dto.SubmitProofRequest;
import com.hrms.task.infrastructure.TaskAssignmentRepository;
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
import java.util.List;
import java.util.Objects;

/** Employee submits daily progress / final work with proof. Keeps approvedProgress unchanged until reviewed. */
@Service
public class SubmitTaskProofUseCase {

    private final TaskRepository taskRepo;
    private final TaskSubmissionRepository submissionRepo;
    private final AccessScopeService scope;
    private final FileStorageService storage;
    private final GetTaskSubmissionsUseCase mapper;
    private final TaskAssignmentSyncService assignmentSync;
    private final TaskActivityService activityService;
    private final TaskNotificationService notificationService;
    private final TaskAssignmentRepository assignmentRepo;

    public SubmitTaskProofUseCase(
            TaskRepository taskRepo,
            TaskSubmissionRepository submissionRepo,
            AccessScopeService scope,
            FileStorageService storage,
            GetTaskSubmissionsUseCase mapper,
            TaskAssignmentSyncService assignmentSync,
            TaskActivityService activityService,
            TaskNotificationService notificationService) {
        this(taskRepo, submissionRepo, scope, storage, mapper, assignmentSync, activityService, notificationService, null);
    }

    @Autowired
    public SubmitTaskProofUseCase(
            TaskRepository taskRepo,
            TaskSubmissionRepository submissionRepo,
            AccessScopeService scope,
            FileStorageService storage,
            GetTaskSubmissionsUseCase mapper,
            TaskAssignmentSyncService assignmentSync,
            TaskActivityService activityService,
            TaskNotificationService notificationService,
            TaskAssignmentRepository assignmentRepo) {
        this.taskRepo = taskRepo;
        this.submissionRepo = submissionRepo;
        this.scope = scope;
        this.storage = storage;
        this.mapper = mapper;
        this.assignmentSync = assignmentSync;
        this.activityService = activityService;
        this.notificationService = notificationService;
        this.assignmentRepo = assignmentRepo;
    }

    @Transactional
    public SubmissionResponse execute(Long taskId, SubmitProofRequest req, String email) {
        Task task = taskRepo.findById(taskId)
                .orElseThrow(() -> scope.badRequest("Task not found with ID: " + taskId));
        if (Boolean.TRUE.equals(task.getIsDeleted())) throw scope.badRequest("Task is deleted");

        Employee emp = scope.currentUser(email);
        scope.assertNotHrReadOnly(emp);

        if (!scope.isAssignedToTask(emp, task))
            throw scope.forbidden("Only an assignee can submit work for this task");

        if (task.getStatus() != TaskStatus.IN_PROGRESS && task.getStatus() != TaskStatus.CHANGE_REQUESTED)
            throw scope.badRequest("Task must be In Progress or Change Requested to submit work. Current status: "
                    + task.getStatus().getDisplayName());

        LocalDateTime now = LocalDateTime.now();
        if (Boolean.TRUE.equals(task.getIsArchived())) {
            throw scope.conflict("Cannot submit work for an archived task");
        }
        if (task.getStartDate() != null && now.toLocalDate().isBefore(task.getStartDate().toLocalDate()))
            throw scope.badRequest("Task has not started yet");

        Integer progress = req.getProgress();
        if (progress == null || progress < 0 || progress > 100)
            throw scope.badRequest("Progress must be between 0 and 100");

        boolean isFinal = Boolean.TRUE.equals(req.getFinalSubmission());
        boolean hasFile = req.getFile() != null && !req.getFile().isEmpty();
        boolean hasLink = StringUtils.hasText(req.getProofLink());

        if (isFinal && !hasFile && !hasLink)
            throw scope.badRequest("Final submission needs proof (file or link)");
        if (!hasFile && !hasLink && !StringUtils.hasText(req.getNote()))
            throw scope.badRequest("Add a note or proof");
        if (req.getHoursSpent() != null && (req.getHoursSpent() < 0 || req.getHoursSpent() > 24))
            throw scope.badRequest("Hours spent must be between 0 and 24");

        if (isFinal) progress = 100;

        String normalizedNote = StringUtils.hasText(req.getNote()) ? req.getNote().trim() : null;
        String normalizedLink = hasLink ? req.getProofLink().trim() : null;
        LocalDate workDate = now.toLocalDate();

        LocalDateTime effectiveDue = task.getEffectiveDueDate() != null ? task.getEffectiveDueDate() : task.getDueDate();
        if (!isFinal && effectiveDue != null && workDate.isAfter(effectiveDue.toLocalDate())) {
            throw scope.conflict("Task deadline has expired; daily reports are disabled until an authorized extension is granted.");
        }

        List<TaskSubmission> recent = submissionRepo.findByTaskOrderBySubmittedAtDesc(task);
        if (!isFinal) {
            boolean hasPendingOrApprovedFinal = recent.stream()
                    .anyMatch(x -> Boolean.TRUE.equals(x.getFinalSubmission())
                            && scope.isSame(x.getSubmittedBy(), emp)
                            && (x.getStatus() == SubmissionStatus.SUBMITTED || x.getStatus() == SubmissionStatus.APPROVED));
            if (hasPendingOrApprovedFinal) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Daily reports are disabled while final work is pending review or completed.");
            }
        }
        if (!recent.isEmpty()) {
            TaskSubmission latest = recent.get(0);
            if (latest.getStatus() == SubmissionStatus.SUBMITTED
                    && scope.isSame(latest.getSubmittedBy(), emp)
                    && latest.getSubmittedAt() != null
                    && latest.getSubmittedAt().isAfter(now.minusSeconds(15))
                    && Objects.equals(latest.getProgressPercent(), progress)
                    && Objects.equals(Boolean.TRUE.equals(latest.getFinalSubmission()), isFinal)
                    && Objects.equals(latest.getNote() != null ? latest.getNote().trim() : null, normalizedNote)
                    && Objects.equals(latest.getProofLink(), normalizedLink)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Duplicate submission detected. Please wait before submitting again.");
            }
        }

        int nextRev = 1;
        Long parentSubmissionId = null;
        if (!isFinal) {
            List<TaskSubmission> sameDay = submissionRepo.findDailyReportsForEmployeeAndDate(taskId, emp.getId(), workDate);
            if (!sameDay.isEmpty()) {
                TaskSubmission latestDay = sameDay.get(0);
                if (!Boolean.TRUE.equals(latestDay.getIsDraft()) && latestDay.getStatus() != SubmissionStatus.REJECTED) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "Today's daily work has already been " + latestDay.getStatus().name().toLowerCase()
                                    + ". You can resubmit only if changes were requested.");
                }
                nextRev = (latestDay.getRevisionNo() != null ? latestDay.getRevisionNo() : 1) + 1;
                parentSubmissionId = latestDay.getId();
            }
        } else {
            boolean alreadyPendingFinal = recent.stream()
                    .anyMatch(x -> Boolean.TRUE.equals(x.getFinalSubmission())
                            && scope.isSame(x.getSubmittedBy(), emp)
                            && (x.getStatus() == SubmissionStatus.SUBMITTED || x.getStatus() == SubmissionStatus.APPROVED));
            if (alreadyPendingFinal) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "A final submission is already pending review or approved.");
            }
            TaskSubmission lastRejectedFinal = recent.stream()
                    .filter(x -> Boolean.TRUE.equals(x.getFinalSubmission())
                            && scope.isSame(x.getSubmittedBy(), emp)
                            && x.getStatus() == SubmissionStatus.REJECTED)
                    .findFirst().orElse(null);
            if (lastRejectedFinal != null) {
                nextRev = (lastRejectedFinal.getRevisionNo() != null ? lastRejectedFinal.getRevisionNo() : 1) + 1;
                parentSubmissionId = lastRejectedFinal.getId();
            }
        }

        Long assignmentId = assignmentRepo != null
                ? assignmentRepo.findFirstByTask_IdAndAssignee_IdAndIsActiveTrueOrderByIsPrimaryDescIdAsc(taskId, emp.getId())
                        .map(TaskAssignment::getId).orElse(null)
                : null;

        TaskSubmission s = new TaskSubmission();
        s.setTask(task);
        s.setAssignmentId(assignmentId);
        s.setSubmittedBy(emp);
        s.setNote(normalizedNote);
        s.setProofLink(normalizedLink);
        s.setProgressPercent(progress);
        s.setHoursSpent(req.getHoursSpent());
        s.setFinalSubmission(isFinal);
        s.setLate(task.getDueDate() != null && now.isAfter(task.getDueDate()));
        s.setSubmittedAt(now);
        s.setSubmissionDate(workDate);
        s.setWorkDate(workDate);
        s.setIsDraft(false);
        s.setRevisionNo(nextRev);
        s.setParentSubmissionId(parentSubmissionId);
        s.setStatus(SubmissionStatus.SUBMITTED);
        s.setCreatedAt(now);
        s.setUpdatedAt(now);

        if (hasFile) {
            FileStorageService.StoredFile f = storage.store(req.getFile(), taskId);
            s.setProofFileName(f.originalName());
            s.setProofFilePath(f.path());
        }

        TaskSubmission savedSub = submissionRepo.save(s);

        // Update ONLY reportedProgress; approvedProgress & task.progress stay at prior approved value until manager reviews
        int existingReported = task.getReportedProgress() == null
                ? (task.getApprovedProgress() != null ? task.getApprovedProgress() : 0)
                : task.getReportedProgress();
        task.setReportedProgress(Math.max(existingReported, progress));
        if (assignmentSync != null) {
            assignmentSync.updateAssigneeReportedProgress(taskId, emp.getId(), progress);
        }
        if (isFinal) {
            if (assignmentSync != null) {
                assignmentSync.markAssigneeStatus(taskId, emp.getId(), "IN_REVIEW", null, now);
            }
            if (assignmentSync == null || assignmentSync.areAllActiveAssignmentsSubmittedOrCompleted(taskId)) {
                task.setStatus(TaskStatus.IN_REVIEW);
            }
            task.setSubmittedAt(now);
        }
        task.setUpdatedAt(now);
        Task saved = taskRepo.save(task);

        if (assignmentSync != null && !isFinal) {
            assignmentSync.syncStatusAndProgress(saved);
        }
        if (activityService != null) {
            activityService.log(saved, emp,
                    isFinal ? "FINAL_SUBMISSION" : "REPORT_SUBMITTED",
                    isFinal ? "status" : "reportedProgress",
                    null,
                    isFinal ? "IN_REVIEW" : String.valueOf(progress),
                    isFinal ? (emp.getFullName() + " submitted final work for review")
                            : (emp.getFullName() + " submitted daily progress (" + progress + "%, awaiting approval)"));
        }
        if (notificationService != null && saved.getAssignedBy() != null) {
            notificationService.notify(saved, saved.getAssignedBy(), emp,
                    isFinal ? "REVIEW_REQUESTED" : "DAILY_SUBMISSION",
                    isFinal ? "Final Work Submitted" : "Daily Progress Submitted",
                    emp.getFullName() + " submitted " + (isFinal ? "final work" : "a daily update")
                            + " on \"" + saved.getTitle() + "\"");
        }

        return mapper.map(savedSub, emp);
    }
}
