package com.hrms.task.application;






import com.hrms.employee.domain.Employee;
import com.hrms.task.domain.PerformanceReview;
import com.hrms.task.domain.RoleType;
import com.hrms.task.dto.PerformanceResponse;
import com.hrms.task.infrastructure.PerformanceReviewRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
public class GetPerformanceListUseCase {

    private final PerformanceReviewRepository repo;
    private final AccessScopeService accessScope;

    public GetPerformanceListUseCase(PerformanceReviewRepository repo) {
        this(repo, null);
    }

    @Autowired
    public GetPerformanceListUseCase(PerformanceReviewRepository repo, AccessScopeService accessScope) {
        this.repo = repo;
        this.accessScope = accessScope;
    }

    public List<PerformanceResponse> execute() {
        return repo.findByIsDeletedFalse()
                .stream()
                .map(this::map)
                .toList();
    }

    public List<PerformanceResponse> execute(String userEmail) {
        return findScopedReviews(userEmail).stream()
                .map(this::map)
                .toList();
    }

    List<PerformanceReview> findScopedReviews(String userEmail) {
        List<PerformanceReview> all = repo.findByIsDeletedFalse();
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
        PerformanceResponse r = new PerformanceResponse();
        r.setId(p.getId());
        r.setEmployeeId(p.getEmployee().getId());
        r.setName(p.getEmployee().getFirstName() + " " + p.getEmployee().getLastName());
        r.setDepartment(p.getEmployee().getDepartment() != null
                ? p.getEmployee().getDepartment().getName() : "");
        r.setRating(p.getRating());
        r.setTotalGoals(p.getTotalGoals());
        r.setAchievedGoals(p.getAchievedGoals());
        r.setImprovementPercent(p.getImprovementPercent());
        r.setStatus(p.getStatus());
        r.setReviewCycle(p.getReviewCycle());
        return r;
    }
}
