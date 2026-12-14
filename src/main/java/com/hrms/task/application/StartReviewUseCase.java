package com.hrms.task.application;



import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;


import com.hrms.task.domain.PerformanceReview;
import com.hrms.task.domain.RoleType;
import com.hrms.task.dto.PerformanceResponse;
import com.hrms.task.dto.StartReviewRequest;
import com.hrms.task.infrastructure.PerformanceReviewRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;

@Service
public class StartReviewUseCase {

    private final PerformanceReviewRepository repo;
    private final EmployeeRepository employeeRepo;
    private final GetPerformanceListUseCase getPerformanceListUseCase;
    private final AccessScopeService accessScope;

    public StartReviewUseCase(
            PerformanceReviewRepository repo,
            EmployeeRepository employeeRepo,
            GetPerformanceListUseCase getPerformanceListUseCase) {
        this(repo, employeeRepo, getPerformanceListUseCase, null);
    }

    @Autowired
    public StartReviewUseCase(
            PerformanceReviewRepository repo,
            EmployeeRepository employeeRepo,
            GetPerformanceListUseCase getPerformanceListUseCase,
            AccessScopeService accessScope) {
        this.repo = repo;
        this.employeeRepo = employeeRepo;
        this.getPerformanceListUseCase = getPerformanceListUseCase;
        this.accessScope = accessScope;
    }

    public PerformanceResponse execute(StartReviewRequest req) {
        return executeInternal(req, null);
    }

    public PerformanceResponse execute(StartReviewRequest req, String userEmail) {
        return executeInternal(req, userEmail);
    }

    private PerformanceResponse executeInternal(StartReviewRequest req, String userEmail) {
        if (req == null || req.getEmployeeId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "employeeId is required");
        }

        Employee employee = employeeRepo.findById(req.getEmployeeId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found"));

        if (accessScope != null) {
            if (userEmail == null || userEmail.isBlank()) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
            }
            Employee actor = accessScope.currentUser(userEmail);
            RoleType actorRole = accessScope.roleOf(actor);
            if (actorRole == RoleType.EMPLOYEE) {
                throw accessScope.forbidden("Employees are not allowed to create performance reviews");
            }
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

        // derive status from rating
        String status = deriveStatus(req.getRating());

        PerformanceReview review = new PerformanceReview();
        review.setEmployee(employee);
        review.setRating(req.getRating());
        review.setTotalGoals(req.getTotalGoals());
        review.setAchievedGoals(req.getAchievedGoals());
        review.setImprovementPercent(req.getImprovementPercent());
        review.setStatus(status);
        review.setReviewCycle(req.getReviewCycle());
        review.setReviewedAt(LocalDateTime.now());
        review.setCreatedAt(LocalDateTime.now());
        review.setIsDeleted(false);

        return getPerformanceListUseCase.map(repo.save(review));
    }

    private String deriveStatus(Double rating) {
        if (rating == null) return "Satisfactory";
        if (rating >= 4.8) return "Outstanding";
        if (rating >= 4.4) return "Excellent";
        if (rating >= 4.0) return "Great";
        if (rating >= 3.5) return "Good";
        return "Satisfactory";
    }
}
