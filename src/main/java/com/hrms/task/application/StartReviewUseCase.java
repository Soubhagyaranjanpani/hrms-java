package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.task.domain.PerformanceReview;
import com.hrms.task.domain.RoleType;
import com.hrms.task.dto.PerformanceResponse;
import com.hrms.task.dto.StartReviewRequest;
import com.hrms.task.dto.TaskPerformanceSummaryDto;
import com.hrms.task.infrastructure.PerformanceReviewRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;

@Service
public class StartReviewUseCase {

    private final PerformanceReviewRepository repo;
    private final EmployeeRepository employeeRepo;
    private final GetPerformanceListUseCase getPerformanceListUseCase;
    private final AccessScopeService accessScope;
    private final TaskPerformanceService performanceService;

    public StartReviewUseCase(
            PerformanceReviewRepository repo,
            EmployeeRepository employeeRepo,
            GetPerformanceListUseCase getPerformanceListUseCase) {
        this(repo, employeeRepo, getPerformanceListUseCase, null, null);
    }

    public StartReviewUseCase(
            PerformanceReviewRepository repo,
            EmployeeRepository employeeRepo,
            GetPerformanceListUseCase getPerformanceListUseCase,
            AccessScopeService accessScope) {
        this(repo, employeeRepo, getPerformanceListUseCase, accessScope, null);
    }

    @Autowired
    public StartReviewUseCase(
            PerformanceReviewRepository repo,
            EmployeeRepository employeeRepo,
            GetPerformanceListUseCase getPerformanceListUseCase,
            AccessScopeService accessScope,
            TaskPerformanceService performanceService) {
        this.repo = repo;
        this.employeeRepo = employeeRepo;
        this.getPerformanceListUseCase = getPerformanceListUseCase;
        this.accessScope = accessScope;
        this.performanceService = performanceService;
    }

    @Transactional
    public PerformanceResponse execute(StartReviewRequest req) {
        return executeInternal(req, null);
    }

    @Transactional
    public PerformanceResponse execute(StartReviewRequest req, String userEmail) {
        return executeInternal(req, userEmail);
    }

    private PerformanceResponse executeInternal(StartReviewRequest req, String userEmail) {
        if (req == null || req.getEmployeeId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "employeeId is required");
        }

        Employee employee = employeeRepo.findById(req.getEmployeeId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found"));

        Employee actor = null;
        if (accessScope != null) {
            if (userEmail == null || userEmail.isBlank()) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
            }
            actor = accessScope.currentUser(userEmail);
            accessScope.assertCanWriteTasks(actor);
            RoleType actorRole = accessScope.roleOf(actor);
            if (accessScope.isSame(actor, employee)) {
                throw accessScope.forbidden("You cannot create a performance review for yourself");
            }
            if (actorRole == RoleType.MANAGER && !accessScope.isManagerOf(actor, employee)) {
                throw accessScope.forbidden("Managers can only create performance reviews for their direct reports");
            }
        }

        if (req.getRating() != null && (req.getRating() < 0.0 || req.getRating() > 5.0)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Rating must be between 0.0 and 5.0");
        }
        if (req.getTotalGoals() != null && req.getTotalGoals() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Total goals cannot be negative");
        }
        if (req.getAchievedGoals() != null && req.getAchievedGoals() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Achieved goals cannot be negative");
        }
        if (req.getPeriodStart() != null && req.getPeriodEnd() != null
                && req.getPeriodEnd().isBefore(req.getPeriodStart())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "periodEnd cannot be before periodStart");
        }

        String cycle = StringUtils.hasText(req.getReviewCycle()) ? req.getReviewCycle().trim() : null;
        PerformanceReview review = cycle != null
                ? repo.findActiveByEmployeeIdAndReviewCycle(employee.getId(), cycle).orElseGet(PerformanceReview::new)
                : new PerformanceReview();

        if (review.getId() != null && Boolean.TRUE.equals(review.getIsFinalized())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This performance review cycle (" + cycle + ") is already finalized");
        }

        LocalDateTime now = LocalDateTime.now();
        review.setEmployee(employee);
        review.setReviewer(actor);
        review.setReviewCycle(cycle);
        review.setPeriodStart(req.getPeriodStart());
        review.setPeriodEnd(req.getPeriodEnd());
        if (StringUtils.hasText(req.getManagerFeedback())) {
            review.setManagerFeedback(req.getManagerFeedback().trim());
        }
        if (review.getCreatedAt() == null) {
            review.setCreatedAt(now);
        }
        review.setReviewedAt(now);
        review.setUpdatedAt(now);
        review.setIsDeleted(false);

        if (performanceService != null) {
            TaskPerformanceSummaryDto summary = performanceService.computeSummary(
                    employee, req.getPeriodStart(), req.getPeriodEnd());
            if (!summary.isHasEvaluationData() && req.getRating() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Cannot generate a performance evaluation when no eligible task or daily report data exists for this employee");
            }
            if (req.getRating() != null) {
                review.setRating(req.getRating());
            }
            PerformanceReview synced = performanceService.syncReviewFromTasks(
                    review, employee, actor, Boolean.TRUE.equals(req.getFinalize()));
            return getPerformanceListUseCase.map(synced);
        }

        // Fallback when performanceService is null in isolated legacy unit tests
        review.setRating(req.getRating());
        review.setTotalGoals(req.getTotalGoals() != null ? req.getTotalGoals() : 0);
        review.setAchievedGoals(req.getAchievedGoals() != null ? req.getAchievedGoals() : 0);
        review.setImprovementPercent(req.getImprovementPercent());
        review.setStatus(deriveStatus(req.getRating()));
        return getPerformanceListUseCase.map(repo.save(review));
    }

    @Transactional
    public PerformanceResponse finalizeReview(Long reviewId, String userEmail) {
        PerformanceReview review = repo.findById(reviewId)
                .filter(r -> !Boolean.TRUE.equals(r.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Performance review not found"));
        Employee actor = accessScope.currentUser(userEmail);
        accessScope.assertCanWriteTasks(actor);
        if (accessScope.roleOf(actor) == RoleType.MANAGER && !accessScope.isManagerOf(actor, review.getEmployee())) {
            throw accessScope.forbidden("Managers can only finalize reviews for direct reports");
        }
        if (Boolean.TRUE.equals(review.getIsFinalized())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Review is already finalized");
        }
        if (performanceService != null && review.getEmployee() != null) {
            PerformanceReview synced = performanceService.syncReviewFromTasks(review, review.getEmployee(), actor, true);
            return getPerformanceListUseCase.map(synced);
        }
        review.setIsFinalized(true);
        review.setFinalizedAt(LocalDateTime.now());
        review.setFinalizedBy(actor);
        review.setCalculationStatus("FINALIZED");
        return getPerformanceListUseCase.map(repo.save(review));
    }

    private String deriveStatus(Double rating) {
        if (rating == null) return "Pending Data";
        if (rating >= 4.5) return "Outstanding";
        if (rating >= 4.0) return "Excellent";
        if (rating >= 3.5) return "Great";
        if (rating >= 3.0) return "Good";
        return "Satisfactory";
    }
}
