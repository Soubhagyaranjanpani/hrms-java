package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.task.domain.Task;
import com.hrms.task.domain.TaskSubmission;
import com.hrms.task.dto.SubmissionResponse;
import com.hrms.task.infrastructure.TaskRepository;
import com.hrms.task.infrastructure.TaskSubmissionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
@RequiredArgsConstructor
public class GetTaskSubmissionsUseCase {

    private final TaskRepository taskRepo;
    private final TaskSubmissionRepository submissionRepo;
    private final AccessScopeService scope;
    private final FileStorageService storage;
    private final TaskDailyReportService dailyReportService;

    public record ProofFile(Resource resource, String filename) {}

    @Transactional(readOnly = true)
    public List<SubmissionResponse> listAuthorizedForViewer(String email) {
        Employee viewer = scope.currentUser(email);
        com.hrms.task.domain.RoleType role = scope.roleOf(viewer);
        return submissionRepo.findAllActiveSubmissionsWithDetails().stream()
                .filter(s -> s.getTask() != null && !Boolean.TRUE.equals(s.getTask().getIsDeleted()))
                .filter(s -> {
                    if (role == com.hrms.task.domain.RoleType.EMPLOYEE) {
                        return s.getSubmittedBy() != null && scope.isSame(viewer, s.getSubmittedBy());
                    }
                    return scope.canViewTask(viewer, s.getTask());
                })
                .map(s -> map(s, viewer))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<SubmissionResponse> execute(Long taskId, String email) {
        Task task = taskRepo.findById(taskId)
                .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found with ID: " + taskId));
        Employee viewer = scope.currentUser(email);
        scope.assertCanViewTask(viewer, task);
        return submissionRepo.findByTaskOrderBySubmittedAtDesc(task).stream()
                .map(s -> map(s, viewer))
                .toList();
    }

    @Transactional(readOnly = true)
    public ProofFile proof(Long submissionId, String email) {
        TaskSubmission s = submissionRepo.findById(submissionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Submission not found"));
        scope.assertCanViewTask(scope.currentUser(email), s.getTask());
        if (s.getProofFilePath() == null)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No proof file on this submission");
        return new ProofFile(storage.load(s.getProofFilePath()), s.getProofFileName());
    }

    SubmissionResponse map(TaskSubmission s) {
        return map(s, null);
    }

    SubmissionResponse map(TaskSubmission s, Employee viewer) {
        SubmissionResponse r = new SubmissionResponse();
        r.setId(s.getId());
        r.setTaskId(s.getTask().getId());
        r.setTaskTitle(s.getTask().getTitle());
        Employee e = s.getSubmittedBy();
        r.setEmployeeId(e.getId());
        r.setEmployeeName(e.getFirstName() + " " + e.getLastName());
        r.setNote(s.getNote());
        r.setProofLink(s.getProofLink());
        r.setProofFileName(s.getProofFileName());
        r.setHasProofFile(s.getProofFilePath() != null);
        r.setProgressPercent(s.getProgressPercent());
        r.setHoursSpent(s.getHoursSpent());
        r.setFinalSubmission(s.getFinalSubmission());
        r.setLate(s.getLate());
        r.setSubmissionDate(s.getSubmissionDate());
        r.setSubmittedAt(s.getSubmittedAt());
        r.setStatus(s.getStatus().name());
        if (s.getReviewedBy() != null)
            r.setReviewedBy(s.getReviewedBy().getFirstName() + " " + s.getReviewedBy().getLastName());
        r.setReviewComment(s.getReviewComment());
        r.setReviewedAt(s.getReviewedAt());
        r.setQualityRating(s.getQualityRating());
        r.setQualityScore(s.getQualityScore());
        r.setRevisionNumber(s.getRevisionNo() != null ? s.getRevisionNo() : 1);
        r.setAssignmentId(s.getAssignmentId());
        r.setApprovedProgressSnapshot(s.getApprovedProgressSnapshot());
        if (viewer != null && dailyReportService != null) {
            r.setCanDelete(dailyReportService.canDeleteReport(viewer, s));
        }
        return r;
    }
}
