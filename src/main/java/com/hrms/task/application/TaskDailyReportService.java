package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.task.domain.*;
import com.hrms.task.dto.BulkDeleteResultResponse;
import com.hrms.task.dto.TaskDailyReportRequest;
import com.hrms.task.dto.TaskDailyReportResponse;
import com.hrms.task.dto.TaskDailyReportReviewRequest;
import com.hrms.task.infrastructure.TaskAssignmentRepository;
import com.hrms.task.infrastructure.TaskRepository;
import com.hrms.task.infrastructure.TaskSubmissionRepository;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Daily work reporting workflow reusing task_submissions (finalSubmission = false)
 * with strict separation of employee-reported progress vs manager-approved progress,
 * traceable revision chains, concurrency protection, and automatic performance sync.
 */
@Service
public class TaskDailyReportService {

    private final TaskRepository taskRepo;
    private final TaskSubmissionRepository submissionRepo;
    private final AccessScopeService scope;
    private final TaskActivityService activityService;
    private final TaskNotificationService notificationService;
    private final TaskAssignmentSyncService assignmentSync;
    private final CreateTaskUseCase createTaskUseCase;
    private final FileStorageService fileStorageService;
    private final EntityManager entityManager;
    private final TaskAssignmentRepository assignmentRepo;
    private final TaskPerformanceService performanceService;

    @Autowired(required = false)
    private TaskCalendarPolicyService calendarPolicyService;

    @Autowired(required = false)
    private com.hrms.attendance.application.AttendanceCalendarSupport calendarSupport;

    public TaskDailyReportService(
            TaskRepository taskRepo,
            TaskSubmissionRepository submissionRepo,
            AccessScopeService scope,
            TaskActivityService activityService,
            TaskNotificationService notificationService) {
        this(taskRepo, submissionRepo, scope, activityService, notificationService,
                null, null, null, null, null, null);
    }

    public TaskDailyReportService(
            TaskRepository taskRepo,
            TaskSubmissionRepository submissionRepo,
            AccessScopeService scope,
            TaskActivityService activityService,
            TaskNotificationService notificationService,
            TaskAssignmentSyncService assignmentSync,
            CreateTaskUseCase createTaskUseCase,
            FileStorageService fileStorageService,
            EntityManager entityManager) {
        this(taskRepo, submissionRepo, scope, activityService, notificationService,
                assignmentSync, createTaskUseCase, fileStorageService, entityManager, null, null);
    }

    @Autowired
    public TaskDailyReportService(
            TaskRepository taskRepo,
            TaskSubmissionRepository submissionRepo,
            AccessScopeService scope,
            TaskActivityService activityService,
            TaskNotificationService notificationService,
            TaskAssignmentSyncService assignmentSync,
            CreateTaskUseCase createTaskUseCase,
            FileStorageService fileStorageService,
            EntityManager entityManager,
            TaskAssignmentRepository assignmentRepo,
            TaskPerformanceService performanceService) {
        this.taskRepo = taskRepo;
        this.submissionRepo = submissionRepo;
        this.scope = scope;
        this.activityService = activityService;
        this.notificationService = notificationService;
        this.assignmentSync = assignmentSync;
        this.createTaskUseCase = createTaskUseCase;
        this.fileStorageService = fileStorageService;
        this.entityManager = entityManager;
        this.assignmentRepo = assignmentRepo;
        this.performanceService = performanceService;
    }

    @Transactional(readOnly = true)
    public List<TaskDailyReportResponse> listAllAuthorized(
            String email,
            Long taskId,
            Long employeeId,
            LocalDate reportDate,
            String status) {
        Employee viewer = scope.currentUser(email);
        RoleType role = scope.roleOf(viewer);
        String normalizedStatus = StringUtils.hasText(status) && !"ALL".equalsIgnoreCase(status)
                ? status.trim().toUpperCase(Locale.ROOT)
                : null;

        return submissionRepo.findAllActiveDailyReports().stream()
                .filter(s -> s.getTask() != null && !Boolean.TRUE.equals(s.getTask().getIsDeleted()))
                .filter(s -> {
                    if (role == RoleType.EMPLOYEE) {
                        return s.getSubmittedBy() != null && scope.isSame(viewer, s.getSubmittedBy());
                    }
                    return scope.canViewTask(viewer, s.getTask());
                })
                .filter(s -> taskId == null || (s.getTask() != null && taskId.equals(s.getTask().getId())))
                .filter(s -> employeeId == null || (s.getSubmittedBy() != null && employeeId.equals(s.getSubmittedBy().getId())))
                .filter(s -> {
                    if (reportDate == null) return true;
                    LocalDate d = s.getWorkDate() != null ? s.getWorkDate() : s.getSubmissionDate();
                    return reportDate.equals(d);
                })
                .filter(s -> {
                    if (normalizedStatus == null) return true;
                    String st = Boolean.TRUE.equals(s.getIsDraft()) ? "DRAFT"
                            : (s.getStatus() != null ? s.getStatus().name() : "SUBMITTED");
                    return normalizedStatus.equals(st);
                })
                .map(s -> map(s, viewer))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TaskDailyReportResponse> listForTask(Long taskId, String email) {
        Task task = taskRepo.findActiveById(taskId)
                .orElseThrow(() -> scope.badRequest("Task not found: " + taskId));
        Employee viewer = scope.currentUser(email);
        scope.assertCanViewTask(viewer, task);
        return submissionRepo.findDailyReportsByTaskId(taskId).stream()
                .map(s -> map(s, viewer))
                .toList();
    }

    @Transactional
    public TaskDailyReportResponse create(Long taskId, TaskDailyReportRequest req, String email) {
        if (req == null) throw scope.badRequest("Daily report payload is required");
        Task task = taskRepo.findActiveById(taskId)
                .orElseThrow(() -> scope.badRequest("Task not found: " + taskId));

        Employee emp = scope.currentUser(email);
        scope.assertNotHrReadOnly(emp);

        if (!scope.isAssignedToTask(emp, task)) {
            throw scope.forbidden("Only an assigned user can submit daily reports for this task");
        }
        if (Boolean.TRUE.equals(task.getIsArchived())) {
            throw scope.conflict("Cannot log daily updates on an archived task");
        }
        if (task.getStatus() == TaskStatus.DRAFT
                || task.getStatus() == TaskStatus.IN_REVIEW
                || task.getStatus() == TaskStatus.COMPLETED
                || task.getStatus() == TaskStatus.REJECTED
                || task.getStatus() == TaskStatus.CANCELLED) {
            throw scope.conflict("Cannot log daily updates on a " + task.getStatus().getDisplayName().toLowerCase() + " task");
        }

        boolean asDraft = Boolean.TRUE.equals(req.getSaveAsDraft());
        validateReportFields(req);
        LocalDate reportDate = req.getReportDate() != null ? req.getReportDate() : LocalDate.now();
        if (emp.getJoiningDate() != null && reportDate.isBefore(emp.getJoiningDate())) {
            throw scope.badRequest("Report date cannot be earlier than employee joining date");
        }
        if (reportDate.isAfter(LocalDate.now())) {
            throw scope.badRequest("Report date cannot be in the future");
        }
        if (task.getStartDate() != null && reportDate.isBefore(task.getStartDate().toLocalDate())) {
            throw scope.badRequest("Cannot submit daily report before task start date");
        }
        LocalDateTime effectiveDue = task.getEffectiveDueDate() != null ? task.getEffectiveDueDate() : task.getDueDate();
        if (!asDraft && effectiveDue != null && reportDate.isAfter(effectiveDue.toLocalDate())) {
            throw scope.conflict("Task deadline has expired; daily reports are disabled until an authorized extension is granted");
        }

        List<TaskSubmission> existingTaskSubs = submissionRepo.findByTaskOrderBySubmittedAtDesc(task);
        if (existingTaskSubs != null) {
            boolean pendingOrApprovedFinal = existingTaskSubs.stream()
                    .anyMatch(x -> Boolean.TRUE.equals(x.getFinalSubmission())
                            && x.getSubmittedBy() != null && scope.isSame(x.getSubmittedBy(), emp)
                            && (x.getStatus() == SubmissionStatus.SUBMITTED || x.getStatus() == SubmissionStatus.APPROVED));
            if (pendingOrApprovedFinal) {
                throw scope.conflict("Daily reports are disabled while final work submission is pending review or approved");
            }
        }

        if (!asDraft && calendarSupport != null) {
            for (com.hrms.leave.domain.Leave lv : calendarSupport.getApprovedLeaves(emp, reportDate, reportDate)) {
                if (!calendarSupport.isHalfDayLeave(lv)) {
                    throw scope.conflict("Daily reporting is disabled on an approved full-day leave date (" + reportDate + ")");
                }
                if (req.getHoursWorked() != null && req.getHoursWorked() > 5.0) {
                    throw scope.badRequest("Half-day approved leave limits logged working hours on " + reportDate + " to 5 hours");
                }
            }
        }

        List<TaskSubmission> sameDate = submissionRepo.findDailyReportsForEmployeeAndDate(taskId, emp.getId(), reportDate);

        int nextRevision = 1;
        Long parentSubmissionId = null;
        if (!sameDate.isEmpty()) {
            TaskSubmission latest = sameDate.get(0);
            if (!asDraft && !Boolean.TRUE.equals(latest.getIsDraft())
                    && latest.getStatus() != SubmissionStatus.REJECTED) {
                throw scope.conflict("A daily report for " + reportDate + " is already "
                        + latest.getStatus().name().toLowerCase()
                        + ". You can revise only if returned for changes.");
            }
            nextRevision = (latest.getRevisionNo() != null ? latest.getRevisionNo() : 1) + 1;
            parentSubmissionId = latest.getId();
        }

        Long assignmentId = resolveAssignmentId(taskId, emp.getId());
        LocalDateTime now = LocalDateTime.now();
        TaskSubmission report = new TaskSubmission();
        report.setTask(task);
        report.setAssignmentId(assignmentId);
        report.setSubmittedBy(emp);
        report.setFinalSubmission(false);
        report.setWorkDate(reportDate);
        report.setSubmissionDate(reportDate);
        report.setPlannedWork(trimOrNull(req.getPlannedWork()));
        report.setCompletedWork(trimOrNull(req.getCompletedWork()));
        report.setNote(trimOrNull(req.getWorkDescription()));
        report.setRemainingWork(trimOrNull(req.getRemainingWork()));
        report.setHoursSpent(req.getHoursWorked());
        Integer reportedPct = req.getCompletionPercentage() != null
                ? req.getCompletionPercentage()
                : (task.getReportedProgress() != null ? task.getReportedProgress() : task.getApprovedProgress());
        report.setProgressPercent(reportedPct);
        report.setBlockers(trimOrNull(req.getBlockers()));
        report.setTomorrowPlan(trimOrNull(req.getTomorrowPlan() != null ? req.getTomorrowPlan() : req.getPlannedWork()));
        report.setDayNumber(computeDayNumber(task, reportDate));
        report.setRemarks(trimOrNull(req.getRemarks()));
        report.setProofLink(trimOrNull(req.getProofLink()));
        report.setIsDraft(asDraft);
        report.setRevisionNo(nextRevision);
        report.setParentSubmissionId(parentSubmissionId);
        report.setLate(effectiveDue != null && reportDate.atTime(23, 59).isAfter(effectiveDue));
        report.setStatus(SubmissionStatus.SUBMITTED);
        report.setCreatedAt(now);
        report.setUpdatedAt(now);
        if (!asDraft) {
            report.setSubmittedAt(now);
        }

        TaskSubmission saved = submissionRepo.save(report);

        if (!asDraft) {
            recordReportedProgressOnly(task, saved, emp, now);
        }

        return map(saved, emp);
    }

    @Transactional
    public TaskDailyReportResponse update(Long reportId, TaskDailyReportRequest req, String email) {
        if (req == null) throw scope.badRequest("Daily report payload is required");
        TaskSubmission report = submissionRepo.findById(reportId)
                .orElseThrow(() -> scope.badRequest("Daily report not found: " + reportId));
        Employee emp = scope.currentUser(email);
        scope.assertNotHrReadOnly(emp);

        if (report.getSubmittedBy() == null || !report.getSubmittedBy().getId().equals(emp.getId())) {
            throw scope.forbidden("You can only edit your own daily report");
        }
        if (!Boolean.TRUE.equals(report.getIsDraft())) {
            throw scope.conflict("Only draft daily reports can be edited directly. Returned reports create a new revision on resubmit.");
        }

        validateReportFields(req);
        if (req.getPlannedWork() != null) report.setPlannedWork(trimOrNull(req.getPlannedWork()));
        if (req.getCompletedWork() != null) report.setCompletedWork(trimOrNull(req.getCompletedWork()));
        if (req.getWorkDescription() != null) report.setNote(trimOrNull(req.getWorkDescription()));
        if (req.getRemainingWork() != null) report.setRemainingWork(trimOrNull(req.getRemainingWork()));
        if (req.getHoursWorked() != null) report.setHoursSpent(req.getHoursWorked());
        if (req.getCompletionPercentage() != null) report.setProgressPercent(req.getCompletionPercentage());
        if (req.getBlockers() != null) report.setBlockers(trimOrNull(req.getBlockers()));
        if (req.getTomorrowPlan() != null) report.setTomorrowPlan(trimOrNull(req.getTomorrowPlan()));
        if (req.getRemarks() != null) report.setRemarks(trimOrNull(req.getRemarks()));
        if (req.getProofLink() != null) report.setProofLink(trimOrNull(req.getProofLink()));
        report.setUpdatedAt(LocalDateTime.now());
        return map(submissionRepo.save(report), emp);
    }

    @Transactional
    public TaskDailyReportResponse submit(Long reportId, String email) {
        TaskSubmission report = submissionRepo.findById(reportId)
                .orElseThrow(() -> scope.badRequest("Daily report not found: " + reportId));
        Employee emp = scope.currentUser(email);
        scope.assertNotHrReadOnly(emp);

        if (report.getSubmittedBy() == null || !report.getSubmittedBy().getId().equals(emp.getId())) {
            throw scope.forbidden("You can only submit your own daily report");
        }
        if (!Boolean.TRUE.equals(report.getIsDraft()) && report.getStatus() == SubmissionStatus.SUBMITTED) {
            throw scope.conflict("Daily report is already submitted");
        }
        if (report.getStatus() == SubmissionStatus.APPROVED) {
            throw scope.conflict("Approved reports cannot be re-submitted");
        }

        LocalDateTime now = LocalDateTime.now();
        TaskSubmission toSubmit;
        if (report.getStatus() == SubmissionStatus.REJECTED) {
            // Preserve rejected report history by creating a traceable new revision
            TaskSubmission rev = new TaskSubmission();
            rev.setTask(report.getTask());
            rev.setAssignmentId(report.getAssignmentId() != null ? report.getAssignmentId()
                    : resolveAssignmentId(report.getTask().getId(), emp.getId()));
            rev.setSubmittedBy(emp);
            rev.setFinalSubmission(false);
            rev.setWorkDate(report.getWorkDate());
            rev.setSubmissionDate(report.getSubmissionDate());
            rev.setPlannedWork(report.getPlannedWork());
            rev.setCompletedWork(report.getCompletedWork());
            rev.setNote(report.getNote());
            rev.setRemainingWork(report.getRemainingWork());
            rev.setHoursSpent(report.getHoursSpent());
            rev.setProgressPercent(report.getProgressPercent());
            rev.setBlockers(report.getBlockers());
            rev.setRemarks(report.getRemarks());
            rev.setProofLink(report.getProofLink());
            rev.setProofFileName(report.getProofFileName());
            rev.setProofFilePath(report.getProofFilePath());
            rev.setLate(report.getLate());
            rev.setIsDraft(false);
            rev.setStatus(SubmissionStatus.SUBMITTED);
            rev.setRevisionNo((report.getRevisionNo() != null ? report.getRevisionNo() : 1) + 1);
            rev.setParentSubmissionId(report.getId());
            rev.setSubmittedAt(now);
            rev.setCreatedAt(now);
            rev.setUpdatedAt(now);
            toSubmit = submissionRepo.save(rev);
        } else {
            report.setIsDraft(false);
            report.setStatus(SubmissionStatus.SUBMITTED);
            report.setSubmittedAt(now);
            report.setUpdatedAt(now);
            toSubmit = submissionRepo.save(report);
        }

        recordReportedProgressOnly(toSubmit.getTask(), toSubmit, emp, now);
        return map(toSubmit, emp);
    }

    @Transactional
    public TaskDailyReportResponse review(Long reportId, TaskDailyReportReviewRequest req, String email) {
        if (req == null) throw scope.badRequest("Review payload is required");
        TaskSubmission report = submissionRepo.findByIdForUpdate(reportId)
                .orElseGet(() -> submissionRepo.findById(reportId)
                        .orElseThrow(() -> scope.badRequest("Daily report not found: " + reportId)));
        Task task = report.getTask();
        Employee reviewer = scope.currentUser(email);

        scope.assertCanWriteTasks(reviewer);
        if (!scope.canReviewTask(reviewer, task)) {
            throw scope.forbidden("You are not authorized to review this daily report");
        }
        if (Boolean.TRUE.equals(report.getIsDraft())) {
            throw scope.badRequest("Cannot review an unsubmitted draft report");
        }
        if (report.getStatus() != SubmissionStatus.SUBMITTED) {
            throw scope.conflict("Daily report has already been reviewed");
        }

        // Prevent approving outdated revisions if a newer revision exists for the same task + employee + date
        LocalDate wd = report.getWorkDate() != null ? report.getWorkDate() : report.getSubmissionDate();
        if (wd != null && report.getSubmittedBy() != null) {
            List<TaskSubmission> sameDate = submissionRepo.findDailyReportsForEmployeeAndDate(
                    task.getId(), report.getSubmittedBy().getId(), wd);
            if (!sameDate.isEmpty() && !sameDate.get(0).getId().equals(report.getId())) {
                throw scope.conflict("Cannot review an outdated daily report revision. Review the latest revision instead.");
            }
        }

        boolean approved = req.getApproved() != null
                ? req.getApproved()
                : "APPROVED".equalsIgnoreCase(req.getDecision());
        if (!approved && !StringUtils.hasText(req.getFeedback())) {
            throw scope.badRequest("Feedback is required when requesting changes on a daily report");
        }

        LocalDateTime now = LocalDateTime.now();
        report.setStatus(approved ? SubmissionStatus.APPROVED : SubmissionStatus.REJECTED);
        report.setReviewedBy(reviewer);
        report.setReviewedAt(now);
        report.setReviewComment(trimOrNull(req.getFeedback()));
        applyQualityFields(report, req.getRating(), req.getRatingScore());
        report.setUpdatedAt(now);

        if (approved) {
            // Apply manager-approved progress snapshot (capped at 99% for non-final daily reports so task completion requires final approval)
            int reportPct = report.getProgressPercent() != null ? report.getProgressPercent() : 0;
            int approvedPct = Boolean.TRUE.equals(report.getFinalSubmission()) ? Math.min(100, reportPct) : Math.min(99, reportPct);
            int curApproved = task.getApprovedProgress() != null ? task.getApprovedProgress()
                    : (task.getProgress() != null ? task.getProgress() : 0);
            boolean newerApprovedExists = wd != null && submissionRepo.findDailyReportsByTaskId(task.getId()).stream()
                    .filter(s -> s.getStatus() == SubmissionStatus.APPROVED && !Boolean.TRUE.equals(s.getIsDraft()))
                    .map(s -> s.getWorkDate() != null ? s.getWorkDate() : s.getSubmissionDate())
                    .filter(Objects::nonNull)
                    .anyMatch(d -> d.isAfter(wd));
            int nextApproved = newerApprovedExists ? Math.max(curApproved, approvedPct) : approvedPct;
            report.setApprovedProgressSnapshot(nextApproved);

            if (assignmentSync != null && report.getSubmittedBy() != null) {
                assignmentSync.updateAssigneeApprovedProgress(task.getId(), report.getSubmittedBy().getId(), nextApproved);
                assignmentSync.rollupAssignmentsToTask(task);
            }
            if (!newerApprovedExists || task.getApprovedProgress() == null || task.getApprovedProgress() < nextApproved) {
                task.setApprovedProgress(nextApproved);
                task.setProgress(nextApproved);
            }
            if (task.getReportedProgress() == null || task.getReportedProgress() < nextApproved) {
                task.setReportedProgress(nextApproved);
            }
            task.setActualHours(computeDeduplicatedTaskHours(task));
            task.setUpdatedAt(now);
            taskRepo.save(task);
            if (task.getParentTask() != null && createTaskUseCase != null) {
                createTaskUseCase.recalculateParentProgress(task.getParentTask());
            }
        } else {
            // Changes requested / rejected: keep approvedProgress untouched! Only refresh reportedProgress & hours from remaining non-rejected submissions.
            submissionRepo.save(report);
            refreshReportedProgressAndHours(task, now);
        }

        TaskSubmission saved = submissionRepo.save(report);

        if (performanceService != null) {
            performanceService.recalculateForTask(task);
        }

        if (activityService != null) {
            activityService.log(task, reviewer,
                    approved ? "REVIEW_APPROVED" : "CHANGES_REQUESTED",
                    "dailyReport",
                    "SUBMITTED",
                    saved.getStatus().name(),
                    "Daily report (" + saved.getWorkDate() + ") "
                            + (approved ? ("approved at " + (task.getApprovedProgress() != null ? task.getApprovedProgress() : 0) + "%")
                            : "returned for changes"));
        }
        if (notificationService != null && saved.getSubmittedBy() != null) {
            notificationService.notify(task, saved.getSubmittedBy(), reviewer,
                    approved ? "DAILY_REPORT_APPROVED" : "DAILY_REPORT_CHANGES_REQUESTED",
                    approved ? "Daily Report Approved" : "Daily Report Returned",
                    reviewer.getFullName() + (approved ? " approved " : " requested changes on ")
                            + "your daily report for \"" + task.getTitle() + "\"");
        }

        return map(saved, reviewer);
    }

    @Transactional
    public BulkDeleteResultResponse deleteReport(Long reportId, String email) {
        if (reportId == null) {
            throw scope.badRequest("Report ID is required");
        }
        return executePhysicalReportDeletion(List.of(reportId), email);
    }

    @Transactional
    public BulkDeleteResultResponse deleteSubmission(Long submissionId, String email) {
        if (submissionId == null) {
            throw scope.badRequest("Submission ID is required");
        }
        return executePhysicalReportDeletion(List.of(submissionId), email);
    }

    @Transactional
    public BulkDeleteResultResponse bulkDeleteReports(List<Long> reportIds, String email) {
        if (reportIds == null || reportIds.isEmpty()) {
            throw scope.badRequest("At least one report ID is required");
        }
        List<Long> uniqueIds = reportIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (uniqueIds.isEmpty()) {
            throw scope.badRequest("At least one valid report ID is required");
        }
        return executePhysicalReportDeletion(uniqueIds, email);
    }

    @Transactional
    public BulkDeleteResultResponse deleteAllAuthorized(
            Long taskId,
            Long employeeId,
            LocalDate reportDate,
            String status,
            boolean includeFinalSubmissions,
            String email) {
        Employee actor = scope.currentUser(email);
        scope.assertNotHrReadOnly(actor);

        if (taskId != null) {
            Task targetTask = taskRepo.findById(taskId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found: " + taskId));
            scope.assertCanViewTask(actor, targetTask);
        }

        String normalizedStatus = StringUtils.hasText(status) && !"ALL".equalsIgnoreCase(status)
                ? status.trim().toUpperCase(Locale.ROOT)
                : null;

        List<TaskSubmission> candidates = submissionRepo.findAllActiveSubmissionsWithDetails().stream()
                .filter(s -> s.getTask() != null && !Boolean.TRUE.equals(s.getTask().getIsDeleted()))
                .filter(s -> includeFinalSubmissions || !Boolean.TRUE.equals(s.getFinalSubmission()))
                .filter(s -> taskId == null || taskId.equals(s.getTask().getId()))
                .filter(s -> employeeId == null || (s.getSubmittedBy() != null && employeeId.equals(s.getSubmittedBy().getId())))
                .filter(s -> {
                    if (reportDate == null) return true;
                    LocalDate d = s.getWorkDate() != null ? s.getWorkDate() : s.getSubmissionDate();
                    return reportDate.equals(d);
                })
                .filter(s -> {
                    if (normalizedStatus == null) return true;
                    String st = Boolean.TRUE.equals(s.getIsDraft()) ? "DRAFT"
                            : (s.getStatus() != null ? s.getStatus().name() : "SUBMITTED");
                    return normalizedStatus.equals(st);
                })
                .filter(s -> canDeleteReport(actor, s))
                .toList();

        if (candidates.isEmpty()) {
            return new BulkDeleteResultResponse(
                    true,
                    "0 authorized task reports matched for deletion",
                    0,
                    List.of()
            );
        }

        List<Long> authorizedIds = candidates.stream().map(TaskSubmission::getId).toList();
        return executePhysicalReportDeletion(authorizedIds, email);
    }

    private BulkDeleteResultResponse executePhysicalReportDeletion(List<Long> uniqueIds, String email) {
        Employee actor = scope.currentUser(email);
        scope.assertNotHrReadOnly(actor);

        List<TaskSubmission> found = submissionRepo.findAllWithTaskByIdIn(uniqueIds);
        if (found.size() != uniqueIds.size()) {
            Set<Long> foundIds = new HashSet<>();
            found.forEach(s -> foundIds.add(s.getId()));
            List<Long> missing = uniqueIds.stream().filter(id -> !foundIds.contains(id)).toList();
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "Task report(s) not found: " + missing);
        }

        for (TaskSubmission report : found) {
            assertCanDeleteReport(actor, report);
        }

        Map<Long, Task> affectedTasks = new LinkedHashMap<>();
        List<String> proofPathsToDelete = new ArrayList<>();
        for (TaskSubmission report : found) {
            if (report.getTask() != null) {
                affectedTasks.putIfAbsent(report.getTask().getId(), report.getTask());
            }
            if (StringUtils.hasText(report.getProofFilePath())) {
                proofPathsToDelete.add(report.getProofFilePath());
            }
        }

        submissionRepo.clearParentSubmissionRefs(uniqueIds);
        int deletedCount = submissionRepo.deleteByIdInPhysical(uniqueIds);
        if (entityManager != null) {
            entityManager.flush();
        }
        if (deletedCount != uniqueIds.size()) {
            throw new IllegalStateException(
                    "Expected to delete " + uniqueIds.size() + " report(s), but deleted " + deletedCount);
        }

        cleanupLegacyDailyReportRows(found);

        LocalDateTime now = LocalDateTime.now();
        for (Task task : affectedTasks.values()) {
            recalculateTaskMetricsAfterReportDelete(task, now);
            if (activityService != null) {
                long deletedForTask = found.stream()
                        .filter(s -> s.getTask() != null && task.getId().equals(s.getTask().getId()))
                        .count();
                activityService.log(task, actor, "REPORT_DELETED", "dailyReport",
                        String.valueOf(deletedForTask), "0",
                        actor.getFullName() + " permanently deleted " + deletedForTask
                                + " task report(s) from \"" + task.getTitle() + "\"");
            }
        }

        scheduleProofFilesCleanup(proofPathsToDelete);

        String msg = deletedCount == 1
                ? "Task report deleted successfully"
                : deletedCount + " task reports deleted successfully";
        return new BulkDeleteResultResponse(true, msg, deletedCount, uniqueIds);
    }

    private void cleanupLegacyDailyReportRows(List<TaskSubmission> deletedReports) {
        if (entityManager == null || deletedReports == null || deletedReports.isEmpty()) {
            return;
        }
        jakarta.persistence.Query probe = entityManager.createNativeQuery(
                "SELECT table_name FROM information_schema.tables " +
                "WHERE table_schema = current_schema() AND table_name IN ('task_daily_reports', 'task_daily_reviews')");
        if (probe == null) {
            return;
        }
        @SuppressWarnings("unchecked")
        List<Object> rows = probe.getResultList();
        if (rows == null || rows.isEmpty()) {
            return;
        }
        Set<String> existing = new HashSet<>();
        for (Object r : rows) {
            if (r != null) existing.add(String.valueOf(r).toLowerCase(Locale.ROOT));
        }
        if (!existing.contains("task_daily_reports")) {
            return;
        }
        for (TaskSubmission s : deletedReports) {
            if (s.getTask() == null || s.getTask().getId() == null
                    || s.getSubmittedBy() == null || s.getSubmittedBy().getId() == null) {
                continue;
            }
            LocalDate reportDate = s.getWorkDate() != null ? s.getWorkDate() : s.getSubmissionDate();
            if (reportDate == null) {
                continue;
            }
            if (existing.contains("task_daily_reviews")) {
                entityManager.createNativeQuery(
                        "DELETE FROM task_daily_reviews WHERE daily_report_id IN (" +
                        "SELECT id FROM task_daily_reports WHERE subtask_id = :taskId AND employee_id = :empId AND report_date = :reportDate)")
                        .setParameter("taskId", s.getTask().getId())
                        .setParameter("empId", s.getSubmittedBy().getId())
                        .setParameter("reportDate", java.sql.Date.valueOf(reportDate))
                        .executeUpdate();
            }
            entityManager.createNativeQuery(
                    "DELETE FROM task_daily_reports WHERE subtask_id = :taskId AND employee_id = :empId AND report_date = :reportDate")
                    .setParameter("taskId", s.getTask().getId())
                    .setParameter("empId", s.getSubmittedBy().getId())
                    .setParameter("reportDate", java.sql.Date.valueOf(reportDate))
                    .executeUpdate();
        }
    }

    public boolean canDeleteReport(Employee actor, TaskSubmission report) {
        if (actor == null || report == null) return false;
        RoleType role = scope.roleOf(actor);
        if (role == RoleType.HR) return false;

        Task task = report.getTask();
        if (role == RoleType.ADMIN) {
            return true;
        }
        if (role == RoleType.MANAGER) {
            if (task != null && scope.canReviewTask(actor, task)) {
                return true;
            }
            return report.getSubmittedBy() != null && scope.isSame(actor, report.getSubmittedBy());
        }
        boolean isOwner = report.getSubmittedBy() != null && scope.isSame(actor, report.getSubmittedBy());
        if (!isOwner) return false;
        return report.getStatus() != SubmissionStatus.APPROVED;
    }

    private void assertCanDeleteReport(Employee actor, TaskSubmission report) {
        RoleType role = scope.roleOf(actor);
        if (role == RoleType.HR) {
            throw scope.forbidden("HR role is strictly read-only for task management");
        }
        if (!canDeleteReport(actor, report)) {
            if (role == RoleType.EMPLOYEE
                    && report.getSubmittedBy() != null
                    && scope.isSame(actor, report.getSubmittedBy())
                    && report.getStatus() == SubmissionStatus.APPROVED) {
                throw scope.conflict("Approved reports cannot be deleted by an employee. Contact your manager or admin.");
            }
            throw scope.forbidden("You are not authorized to delete task report #" + report.getId());
        }
    }

    private void recalculateTaskMetricsAfterReportDelete(Task task, LocalDateTime now) {
        if (task == null || task.getId() == null) return;
        Task freshTask = taskRepo.findById(task.getId()).orElse(null);
        if (freshTask == null || Boolean.TRUE.equals(freshTask.getIsDeleted())) return;

        List<TaskSubmission> remaining = submissionRepo.findByTaskOrderBySubmittedAtDesc(freshTask);
        List<TaskSubmission> valid = remaining.stream()
                .filter(s -> !Boolean.TRUE.equals(s.getIsDraft()))
                .filter(s -> s.getStatus() != SubmissionStatus.REJECTED)
                .toList();

        freshTask.setActualHours((int) Math.round(computeDeduplicatedHoursFromList(valid)));

        boolean hasActiveFinal = valid.stream().anyMatch(s -> Boolean.TRUE.equals(s.getFinalSubmission()));
        boolean hasApprovedFinal = valid.stream()
                .anyMatch(s -> Boolean.TRUE.equals(s.getFinalSubmission()) && s.getStatus() == SubmissionStatus.APPROVED);

        if (freshTask.getStatus() == TaskStatus.IN_REVIEW && !hasActiveFinal) {
            freshTask.setStatus(TaskStatus.IN_PROGRESS);
            freshTask.setSubmittedAt(null);
        } else if (freshTask.getStatus() == TaskStatus.COMPLETED && !hasApprovedFinal && valid.stream()
                .noneMatch(s -> s.getStatus() == SubmissionStatus.APPROVED && Integer.valueOf(100).equals(s.getProgressPercent()))) {
            // If an authorized admin/manager deleted the only final approval record, revert completion cleanly
            freshTask.setStatus(TaskStatus.IN_PROGRESS);
            freshTask.setCompletedAt(null);
            freshTask.setCompletedLate(false);
        }

        if (freshTask.getStatus() != TaskStatus.COMPLETED && freshTask.getStatus() != TaskStatus.REJECTED
                && freshTask.getStatus() != TaskStatus.CANCELLED) {
            // Restore latest valid approved progress from remaining APPROVED submissions (never from unapproved submissions!)
            int restoredApproved = valid.stream()
                    .filter(s -> s.getStatus() == SubmissionStatus.APPROVED)
                    .map(s -> s.getApprovedProgressSnapshot() != null
                            ? s.getApprovedProgressSnapshot()
                            : (s.getProgressPercent() != null ? Math.min(99, s.getProgressPercent()) : 0))
                    .max(Integer::compare)
                    .orElse(0);
            int maxReported = valid.stream()
                    .map(TaskSubmission::getProgressPercent)
                    .filter(Objects::nonNull)
                    .max(Integer::compare)
                    .orElse(restoredApproved);
            freshTask.setApprovedProgress(restoredApproved);
            freshTask.setProgress(restoredApproved);
            freshTask.setReportedProgress(Math.max(restoredApproved, maxReported));
        }

        freshTask.setUpdatedAt(now);
        Task saved = taskRepo.save(freshTask);

        if (assignmentSync != null) {
            // Sync each assignee's approved/reported progress from their remaining submissions
            if (assignmentRepo != null) {
                for (TaskAssignment ta : assignmentRepo.findByTask_IdAndIsActiveTrueOrderByIsPrimaryDescAssignedAtAsc(saved.getId())) {
                    if (ta.getAssignee() == null) continue;
                    Long empId = ta.getAssignee().getId();
                    int empApproved = valid.stream()
                            .filter(s -> s.getSubmittedBy() != null && empId.equals(s.getSubmittedBy().getId()))
                            .filter(s -> s.getStatus() == SubmissionStatus.APPROVED)
                            .map(s -> s.getApprovedProgressSnapshot() != null ? s.getApprovedProgressSnapshot()
                                    : (s.getProgressPercent() != null ? Math.min(99, s.getProgressPercent()) : 0))
                            .max(Integer::compare)
                            .orElse(0);
                    int empReported = valid.stream()
                            .filter(s -> s.getSubmittedBy() != null && empId.equals(s.getSubmittedBy().getId()))
                            .map(TaskSubmission::getProgressPercent)
                            .filter(Objects::nonNull)
                            .max(Integer::compare)
                            .orElse(empApproved);
                    ta.setApprovedProgress(empApproved);
                    ta.setProgressPercent(empApproved);
                    ta.setReportedProgress(Math.max(empApproved, empReported));
                    ta.setUpdatedAt(now);
                    assignmentRepo.save(ta);
                }
            }
            assignmentSync.syncStatusAndProgress(saved);
        }
        if (saved.getParentTask() != null && createTaskUseCase != null) {
            createTaskUseCase.recalculateParentProgress(saved.getParentTask());
        }
        if (performanceService != null) {
            performanceService.recalculateForTask(saved);
        }
    }

    private void recordReportedProgressOnly(Task task, TaskSubmission saved, Employee emp, LocalDateTime now) {
        if (task == null) return;
        // Starting work automatically moves PENDING_APPROVAL -> IN_PROGRESS when employee logs a daily report
        if (task.getStatus() == TaskStatus.PENDING_APPROVAL) {
            task.setStatus(TaskStatus.IN_PROGRESS);
            if (task.getAcceptedAt() == null) {
                task.setAcceptedAt(now);
            }
            if (activityService != null) {
                activityService.log(task, emp, "STATUS_CHANGED", "status",
                        "PENDING_APPROVAL", "IN_PROGRESS",
                        emp.getFullName() + " started work via daily report");
            }
        }
        if (saved.getProgressPercent() != null) {
            int reported = Math.max(0, Math.min(100, saved.getProgressPercent()));
            int curReported = task.getReportedProgress() != null ? task.getReportedProgress() : 0;
            task.setReportedProgress(Math.max(curReported, reported));
            if (assignmentSync != null && emp != null) {
                assignmentSync.updateAssigneeReportedProgress(task.getId(), emp.getId(), reported);
            }
        }
        // Note: approvedProgress and task.progress are NOT increased until Manager approves!
        task.setActualHours(computeDeduplicatedTaskHours(task));
        task.setUpdatedAt(now);
        taskRepo.save(task);

        if (assignmentSync != null) {
            assignmentSync.syncStatusAndProgress(task);
        }
        if (activityService != null) {
            activityService.log(task, emp, "REPORT_SUBMITTED", "dailyReport", null,
                    String.valueOf(saved.getProgressPercent()),
                    emp.getFullName() + " submitted daily report for " + saved.getWorkDate()
                            + " (rev " + saved.getRevisionNo() + ", reported " + saved.getProgressPercent() + "%)");
        }
        if (notificationService != null && task.getAssignedBy() != null) {
            notificationService.notify(task, task.getAssignedBy(), emp, "DAILY_SUBMISSION",
                    "Daily Report Submitted",
                    emp.getFullName() + " submitted a daily report for \"" + task.getTitle() + "\"");
        }
    }

    private void refreshReportedProgressAndHours(Task task, LocalDateTime now) {
        if (task == null || task.getId() == null) return;
        List<TaskSubmission> remaining = submissionRepo.findByTaskOrderBySubmittedAtDesc(task);
        List<TaskSubmission> valid = remaining.stream()
                .filter(s -> !Boolean.TRUE.equals(s.getIsDraft()))
                .filter(s -> s.getStatus() != SubmissionStatus.REJECTED)
                .toList();
        int approved = task.getApprovedProgress() != null ? task.getApprovedProgress() : 0;
        int maxReported = valid.stream()
                .map(TaskSubmission::getProgressPercent)
                .filter(Objects::nonNull)
                .max(Integer::compare)
                .orElse(approved);
        task.setReportedProgress(Math.max(approved, maxReported));
        task.setActualHours((int) Math.round(computeDeduplicatedHoursFromList(valid)));
        task.setUpdatedAt(now);
        taskRepo.save(task);
    }

    private int computeDeduplicatedTaskHours(Task task) {
        if (task == null || task.getId() == null) return 0;
        List<TaskSubmission> all = submissionRepo.findByTaskOrderBySubmittedAtDesc(task);
        return (int) Math.round(computeDeduplicatedHoursFromList(all));
    }

    private double computeDeduplicatedHoursFromList(List<TaskSubmission> list) {
        if (list == null || list.isEmpty()) return 0.0;
        Map<String, TaskSubmission> latestDaily = new HashMap<>();
        double finalHours = 0.0;
        for (TaskSubmission s : list) {
            if (Boolean.TRUE.equals(s.getIsDraft()) || s.getStatus() == SubmissionStatus.REJECTED) continue;
            if (Boolean.TRUE.equals(s.getFinalSubmission())) {
                if (s.getHoursSpent() != null && s.getHoursSpent() > 0) finalHours += s.getHoursSpent();
                continue;
            }
            Long empId = s.getSubmittedBy() != null ? s.getSubmittedBy().getId() : 0L;
            LocalDate d = s.getWorkDate() != null ? s.getWorkDate() : s.getSubmissionDate();
            String key = empId + "#" + (d != null ? d : "NA");
            TaskSubmission prev = latestDaily.get(key);
            int rev = s.getRevisionNo() != null ? s.getRevisionNo() : 1;
            int prevRev = prev != null && prev.getRevisionNo() != null ? prev.getRevisionNo() : 0;
            if (prev == null || rev > prevRev) {
                latestDaily.put(key, s);
            }
        }
        double dailyHours = latestDaily.values().stream()
                .map(TaskSubmission::getHoursSpent)
                .filter(Objects::nonNull)
                .mapToDouble(Double::doubleValue)
                .sum();
        return dailyHours + finalHours;
    }

    private Long resolveAssignmentId(Long taskId, Long empId) {
        if (assignmentRepo == null || taskId == null || empId == null) return null;
        return assignmentRepo.findFirstByTask_IdAndAssignee_IdAndIsActiveTrueOrderByIsPrimaryDescIdAsc(taskId, empId)
                .map(TaskAssignment::getId)
                .orElse(null);
    }

    private void applyQualityFields(TaskSubmission report, String rating, Integer ratingScore) {
        String normRating = StringUtils.hasText(rating) ? rating.trim().toUpperCase(Locale.ROOT) : null;
        Integer score = ratingScore;
        if (score == null && normRating != null) {
            score = switch (normRating) {
                case "HIGH" -> 3;
                case "MEDIUM" -> 2;
                case "LOW" -> 1;
                default -> null;
            };
        } else if (normRating == null && score != null) {
            normRating = switch (score) {
                case 3 -> "HIGH";
                case 2 -> "MEDIUM";
                case 1 -> "LOW";
                default -> null;
            };
        }
        if (score != null && (score < 1 || score > 3)) {
            throw scope.badRequest("Quality rating score must be 1 (LOW), 2 (MEDIUM), or 3 (HIGH)");
        }
        report.setQualityRating(normRating);
        report.setQualityScore(score);
    }

    private void scheduleProofFilesCleanup(List<String> proofPaths) {
        if (fileStorageService == null || proofPaths == null || proofPaths.isEmpty()) return;
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    proofPaths.forEach(fileStorageService::deleteQuietly);
                }
            });
        } else {
            proofPaths.forEach(fileStorageService::deleteQuietly);
        }
    }

    private void validateReportFields(TaskDailyReportRequest req) {
        if (req.getHoursWorked() != null && (req.getHoursWorked() < 0 || req.getHoursWorked() > 24)) {
            throw scope.badRequest("Hours worked must be between 0 and 24");
        }
        if (req.getCompletionPercentage() != null
                && (req.getCompletionPercentage() < 0 || req.getCompletionPercentage() > 100)) {
            throw scope.badRequest("Completion percentage must be between 0 and 100");
        }
        if (!Boolean.TRUE.equals(req.getSaveAsDraft())
                && !StringUtils.hasText(req.getWorkDescription())
                && !StringUtils.hasText(req.getCompletedWork())) {
            throw scope.badRequest("Work description or completed work summary is required");
        }
    }

    @Transactional
    public TaskDailyReportResponse attachProofFile(
            Long reportId,
            org.springframework.web.multipart.MultipartFile file,
            String email) {
        if (file == null || file.isEmpty()) {
            throw scope.badRequest("Proof file is required");
        }
        TaskSubmission report = submissionRepo.findById(reportId)
                .orElseThrow(() -> scope.badRequest("Daily report not found: " + reportId));
        Employee emp = scope.currentUser(email);
        scope.assertNotHrReadOnly(emp);
        if (report.getSubmittedBy() == null || !report.getSubmittedBy().getId().equals(emp.getId())) {
            throw scope.forbidden("You can only attach proof to your own daily report");
        }
        if (fileStorageService == null) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "File storage unavailable");
        }
        FileStorageService.StoredFile stored = fileStorageService.store(file, report.getTask().getId());
        report.setProofFileName(stored.originalName());
        report.setProofFilePath(stored.path());
        report.setUpdatedAt(LocalDateTime.now());
        return map(submissionRepo.save(report), emp);
    }

    private int computeDayNumber(Task task, LocalDate reportDate) {
        if (task == null || reportDate == null) return 1;
        LocalDate start = task.getStartDate() != null ? task.getStartDate().toLocalDate()
                : (task.getCreatedAt() != null ? task.getCreatedAt().toLocalDate() : reportDate);
        if (reportDate.isBefore(start)) return 1;
        return (int) (java.time.temporal.ChronoUnit.DAYS.between(start, reportDate) + 1);
    }

    private String trimOrNull(String v) {
        return StringUtils.hasText(v) ? v.trim() : null;
    }

    private TaskDailyReportResponse map(TaskSubmission s) {
        return map(s, null);
    }

    private TaskDailyReportResponse map(TaskSubmission s, Employee viewer) {
        TaskDailyReportResponse r = new TaskDailyReportResponse();
        r.setId(s.getId());
        r.setAssignmentId(s.getAssignmentId());
        if (s.getTask() != null) {
            r.setTaskId(s.getTask().getId());
            r.setTaskCode(s.getTask().getTaskCode() != null
                    ? s.getTask().getTaskCode()
                    : String.format("TSK-%04d", s.getTask().getId()));
            r.setTaskTitle(s.getTask().getTitle());
            r.setTaskApprovedProgress(s.getTask().getApprovedProgress() != null
                    ? s.getTask().getApprovedProgress() : s.getTask().getProgress());
            r.setTaskReportedProgress(s.getTask().getReportedProgress() != null
                    ? s.getTask().getReportedProgress() : r.getTaskApprovedProgress());
        }
        if (s.getSubmittedBy() != null) {
            r.setEmployeeId(s.getSubmittedBy().getId());
            r.setEmployeeName(s.getSubmittedBy().getFullName());
            if (s.getSubmittedBy().getManager() != null) {
                r.setManagerId(s.getSubmittedBy().getManager().getId());
                r.setManagerName(s.getSubmittedBy().getManager().getFullName());
            } else if (s.getTask() != null && s.getTask().getAssignedBy() != null) {
                r.setManagerId(s.getTask().getAssignedBy().getId());
                r.setManagerName(s.getTask().getAssignedBy().getFullName());
            }
        }
        LocalDate wd = s.getWorkDate() != null ? s.getWorkDate() : s.getSubmissionDate();
        r.setReportDate(wd);
        r.setDayNumber(s.getDayNumber() != null ? s.getDayNumber() : computeDayNumber(s.getTask(), wd));
        r.setPlannedWork(s.getPlannedWork());
        r.setCompletedWork(s.getCompletedWork());
        r.setWorkDescription(s.getNote());
        r.setRemainingWork(s.getRemainingWork());
        r.setHoursWorked(s.getHoursSpent());
        r.setCompletionPercentage(s.getProgressPercent());
        r.setBlockers(s.getBlockers());
        r.setTomorrowPlan(s.getTomorrowPlan() != null ? s.getTomorrowPlan() : s.getPlannedWork());
        r.setRemarks(s.getRemarks());
        r.setProofLink(s.getProofLink());
        r.setProofFileName(s.getProofFileName());
        r.setHasProofFile(s.getProofFilePath() != null);
        r.setIsDraft(Boolean.TRUE.equals(s.getIsDraft()));
        r.setStatus(Boolean.TRUE.equals(s.getIsDraft()) ? "DRAFT"
                : (s.getStatus() != null ? s.getStatus().name() : "SUBMITTED"));
        r.setRevisionNumber(s.getRevisionNo() != null ? s.getRevisionNo() : 1);
        r.setParentReportId(s.getParentSubmissionId());
        r.setSubmittedAt(s.getSubmittedAt());
        if (s.getReviewedBy() != null) {
            r.setReviewedById(s.getReviewedBy().getId());
            r.setReviewedByName(s.getReviewedBy().getFullName());
        }
        r.setReviewedAt(s.getReviewedAt());
        r.setReviewFeedback(s.getReviewComment());
        r.setQualityRating(s.getQualityRating());
        r.setQualityScore(s.getQualityScore());
        r.setApprovedProgressSnapshot(s.getApprovedProgressSnapshot());
        r.setCreatedAt(s.getCreatedAt() != null ? s.getCreatedAt() : s.getSubmittedAt());
        r.setUpdatedAt(s.getUpdatedAt());
        if (viewer != null) {
            r.setCanDelete(canDeleteReport(viewer, s));
        }
        return r;
    }
}
