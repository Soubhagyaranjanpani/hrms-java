package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.task.domain.PerformanceReview;
import com.hrms.task.domain.PerformanceTaskContribution;
import com.hrms.task.domain.RoleType;
import com.hrms.task.dto.PerformanceResponse;
import com.hrms.task.infrastructure.PerformanceReviewRepository;
import com.hrms.task.infrastructure.PerformanceTaskContributionRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
public class GetPerformanceListUseCase {

    private final PerformanceReviewRepository repo;
    private final AccessScopeService accessScope;
    private final PerformanceTaskContributionRepository contributionRepo;

    public GetPerformanceListUseCase(PerformanceReviewRepository repo) {
        this(repo, null, null);
    }

    public GetPerformanceListUseCase(PerformanceReviewRepository repo, AccessScopeService accessScope) {
        this(repo, accessScope, null);
    }

    @Autowired
    public GetPerformanceListUseCase(
            PerformanceReviewRepository repo,
            AccessScopeService accessScope,
            PerformanceTaskContributionRepository contributionRepo) {
        this.repo = repo;
        this.accessScope = accessScope;
        this.contributionRepo = contributionRepo;
    }

    @Transactional(readOnly = true)
    public List<PerformanceResponse> execute() {
        return mapBatch(repo.findActiveWithEmployee());
    }

    @Transactional(readOnly = true)
    public List<PerformanceResponse> execute(String userEmail) {
        return mapBatch(findScopedReviews(userEmail));
    }

    private List<PerformanceResponse> mapBatch(List<PerformanceReview> reviews) {
        if (reviews == null || reviews.isEmpty()) return List.of();
        Map<Long, List<PerformanceTaskContribution>> contribsByReviewId = Collections.emptyMap();
        if (contributionRepo != null) {
            List<Long> reviewIds = reviews.stream()
                    .map(PerformanceReview::getId)
                    .filter(Objects::nonNull)
                    .toList();
            if (!reviewIds.isEmpty()) {
                List<PerformanceTaskContribution> allContribs =
                        contributionRepo.findByPerformanceReviewIdInWithTask(reviewIds);
                if (allContribs != null && !allContribs.isEmpty()) {
                    contribsByReviewId = allContribs.stream()
                            .filter(c -> c.getPerformanceReview() != null && c.getPerformanceReview().getId() != null)
                            .collect(Collectors.groupingBy(c -> c.getPerformanceReview().getId()));
                }
            }
        }
        final Map<Long, List<PerformanceTaskContribution>> preloaded = contribsByReviewId;
        return reviews.stream()
                .map(p -> map(p, preloaded.get(p.getId())))
                .toList();
    }

    List<PerformanceReview> findScopedReviews(String userEmail) {
        List<PerformanceReview> all = repo.findActiveWithEmployee();
        if (accessScope == null) {
            return all;
        }
        if (userEmail == null || userEmail.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        Employee viewer = accessScope.currentUser(userEmail);
        RoleType role = accessScope.roleOf(viewer);
        if (role == RoleType.ADMIN || role == RoleType.HR) {
            return all;
        }
        return all.stream()
                .filter(p -> p.getEmployee() != null && (
                        accessScope.isSame(viewer, p.getEmployee())
                                || (role == RoleType.MANAGER && accessScope.isManagerOf(viewer, p.getEmployee()))
                ))
                .toList();
    }

    PerformanceResponse map(PerformanceReview p) {
        List<PerformanceTaskContribution> contribs = (contributionRepo != null && p.getId() != null)
                ? contributionRepo.findByPerformanceReviewIdWithTask(p.getId())
                : List.of();
        return map(p, contribs);
    }

    private PerformanceResponse map(PerformanceReview p, List<PerformanceTaskContribution> contribs) {
        PerformanceResponse r = new PerformanceResponse();
        r.setId(p.getId());
        Employee e = p.getEmployee();
        if (e != null) {
            r.setEmployeeId(e.getId());
            r.setEmployeeCode(e.getEmployeeCode());
            r.setName(e.getFullName());
            r.setRoleName(e.getRole() != null ? e.getRole().getName() : null);
            if (e.getDepartment() != null) {
                r.setDepartment(e.getDepartment().getName());
                r.setDepartmentId(e.getDepartment().getId());
            } else {
                r.setDepartment("");
            }
            if (e.getBranch() != null) {
                r.setBranchName(e.getBranch().getName());
                r.setBranchId(e.getBranch().getId());
            }
        }
        r.setRating(p.getRating());
        r.setTotalGoals(p.getTotalGoals());
        r.setAchievedGoals(p.getAchievedGoals());
        r.setImprovementPercent(p.getImprovementPercent());
        r.setStatus(p.getStatus());
        r.setReviewCycle(p.getReviewCycle());
        r.setPeriodStart(p.getPeriodStart());
        r.setPeriodEnd(p.getPeriodEnd());

        r.setTotalAssignedTasks(p.getTotalAssignedTasks());
        r.setEligibleTasks(p.getEligibleTasks());
        r.setCompletedTasks(p.getCompletedTasks());
        r.setPendingTasks(p.getPendingTasks());
        r.setOverdueTasks(p.getOverdueTasks());
        r.setOnTimeCompletedTasks(p.getOnTimeCompletedTasks());
        r.setLateCompletedTasks(p.getLateCompletedTasks());
        r.setTaskCompletionRate(p.getTaskCompletionRate() != null ? p.getTaskCompletionRate().doubleValue() : null);
        r.setOnTimeDeliveryRate(p.getOnTimeDeliveryRate() != null ? p.getOnTimeDeliveryRate().doubleValue() : null);
        r.setAvgApprovedProgress(p.getAvgApprovedProgress() != null ? p.getAvgApprovedProgress().doubleValue() : null);
        r.setReportApprovalRate(p.getReportApprovalRate() != null ? p.getReportApprovalRate().doubleValue() : null);
        r.setReportingConsistencyRate(p.getReportingConsistencyRate() != null ? p.getReportingConsistencyRate().doubleValue() : null);
        r.setDailyReportsSubmitted(p.getDailyReportsSubmitted());
        r.setDailyReportsApproved(p.getDailyReportsApproved());
        r.setRevisionRequestsCount(p.getRevisionRequestsCount());
        r.setManagerQualityRating(p.getManagerQualityRating() != null ? p.getManagerQualityRating().doubleValue() : null);
        r.setActualHours(p.getActualHours() != null ? p.getActualHours().doubleValue() : 0.0);
        r.setEstimatedHours(p.getEstimatedHours() != null ? p.getEstimatedHours().doubleValue() : 0.0);
        r.setCompositeScore(p.getCompositeScore() != null ? p.getCompositeScore().doubleValue() : null);
        r.setCalculationStatus(p.getCalculationStatus());
        r.setIsFinalized(Boolean.TRUE.equals(p.getIsFinalized()));
        r.setPolicyIsOfficial(p.getScoringPolicy() != null && Boolean.TRUE.equals(p.getScoringPolicy().getIsOfficial()));
        r.setManagerFeedback(p.getManagerFeedback());
        r.setReviewerName(p.getReviewer() != null ? p.getReviewer().getFullName() : null);
        r.setReviewedAt(p.getReviewedAt());

        if (contribs != null && !contribs.isEmpty()) {
            r.setTaskContributions(contribs.stream().map(c -> {
                PerformanceResponse.TaskContributionItem item = new PerformanceResponse.TaskContributionItem();
                if (c.getTask() != null) {
                    item.setTaskId(c.getTask().getId());
                    item.setTaskCode(c.getTask().getTaskCode() != null ? c.getTask().getTaskCode()
                            : String.format("TSK-%04d", c.getTask().getId()));
                    item.setTaskTitle(c.getTask().getTitle());
                }
                item.setTaskStatus(c.getTaskStatus());
                item.setApprovedProgress(c.getApprovedProgress());
                item.setAllocationWeight(c.getAllocationWeight() != null ? c.getAllocationWeight().doubleValue() : 100.0);
                item.setCompletedOnTime(c.getCompletedOnTime());
                item.setCompletedLate(Boolean.TRUE.equals(c.getCompletedLate()));
                item.setDueDate(c.getDueDate());
                item.setCompletedAt(c.getCompletedAt());
                item.setActualHours(c.getActualHours() != null ? c.getActualHours().doubleValue() : 0.0);
                item.setEstimatedHours(c.getEstimatedHours() != null ? c.getEstimatedHours().doubleValue() : 0.0);
                item.setApprovedReportsCount(c.getApprovedReportsCount());
                item.setRejectedReportsCount(c.getRejectedReportsCount());
                item.setAvgQualityScore(c.getAvgQualityScore() != null ? c.getAvgQualityScore().doubleValue() : null);
                return item;
            }).toList());
        }
        return r;
    }
}
