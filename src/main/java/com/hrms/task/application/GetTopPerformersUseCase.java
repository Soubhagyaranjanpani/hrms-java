package com.hrms.task.application;




import com.hrms.task.domain.PerformanceReview;
import com.hrms.task.dto.TopPerformerResponse;
import com.hrms.task.infrastructure.PerformanceReviewRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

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

    public List<TopPerformerResponse> execute() {
        return toTopResponses(repo.findTop3ByIsDeletedFalseOrderByRatingDesc());
    }

    public List<TopPerformerResponse> execute(String userEmail) {
        if (listUseCase == null) {
            return execute();
        }
        List<PerformanceReview> scoped = listUseCase.findScopedReviews(userEmail).stream()
                .sorted(Comparator.comparing(
                        PerformanceReview::getRating,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(3)
                .toList();
        return toTopResponses(scoped);
    }

    private List<TopPerformerResponse> toTopResponses(List<PerformanceReview> reviews) {
        return reviews.stream()
                .map(p -> {
                    TopPerformerResponse r = new TopPerformerResponse();
                    r.setEmployeeId(p.getEmployee().getId());
                    r.setName(p.getEmployee().getFirstName() + " " + p.getEmployee().getLastName());
                    r.setDepartment(p.getEmployee().getDepartment() != null
                            ? p.getEmployee().getDepartment().getName() : "");
                    r.setRating(p.getRating());
                    return r;
                })
                .toList();
    }
}
