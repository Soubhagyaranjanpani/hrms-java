package com.hrms.task.application;

import com.hrms.task.domain.PerformanceReview;
import com.hrms.task.dto.TopPerformerResponse;
import com.hrms.task.infrastructure.PerformanceReviewRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;

@Service
public class GetTopPerformersUseCase {

    private final PerformanceReviewRepository repo;
    private final GetPerformanceListUseCase listUseCase;

    public GetTopPerformersUseCase(PerformanceReviewRepository repo) {
        this(repo, null);
    }

    @Autowired
    public GetTopPerformersUseCase(
            PerformanceReviewRepository repo,
            GetPerformanceListUseCase listUseCase) {
        this.repo = repo;
        this.listUseCase = listUseCase;
    }

    @Transactional(readOnly = true)
    public List<TopPerformerResponse> execute() {
        return toTopResponses(repo.findTop3ByIsDeletedFalseOrderByRatingDesc().stream()
                .filter(p -> p.getRating() != null)
                .toList());
    }

    @Transactional(readOnly = true)
    public List<TopPerformerResponse> execute(String userEmail) {
        if (listUseCase == null) {
            return execute();
        }
        List<PerformanceReview> scoped = listUseCase.findScopedReviews(userEmail).stream()
                .filter(p -> p.getRating() != null)
                .sorted(Comparator.comparing(
                        PerformanceReview::getRating,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(3)
                .toList();
        return toTopResponses(scoped);
    }

    private List<TopPerformerResponse> toTopResponses(List<PerformanceReview> reviews) {
        return reviews.stream()
                .filter(p -> p.getEmployee() != null)
                .map(p -> {
                    TopPerformerResponse r = new TopPerformerResponse();
                    r.setEmployeeId(p.getEmployee().getId());
                    r.setName(p.getEmployee().getFullName());
                    r.setDepartment(p.getEmployee().getDepartment() != null
                            ? p.getEmployee().getDepartment().getName() : "");
                    r.setRating(p.getRating());
                    r.setImprovementPercent(p.getImprovementPercent());
                    return r;
                })
                .toList();
    }
}
