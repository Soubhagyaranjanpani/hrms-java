package com.hrms.task.application;

import com.hrms.task.domain.PerformanceReview;
import com.hrms.task.dto.PerformanceStatsResponse;
import com.hrms.task.infrastructure.PerformanceReviewRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class GetPerformanceStatsUseCase {

    private final PerformanceReviewRepository repo;
    private final GetPerformanceListUseCase listUseCase;

    public GetPerformanceStatsUseCase(PerformanceReviewRepository repo) {
        this(repo, null);
    }

    @Autowired
    public GetPerformanceStatsUseCase(
            PerformanceReviewRepository repo,
            GetPerformanceListUseCase listUseCase) {
        this.repo = repo;
        this.listUseCase = listUseCase;
    }

    public PerformanceStatsResponse execute(String userEmail) {
        if (listUseCase == null) {
            return execute();
        }
        List<PerformanceReview> reviews = listUseCase.findScopedReviews(userEmail);
        return buildStats(reviews);
    }

    public PerformanceStatsResponse execute() {
        return buildStats(repo.findByIsDeletedFalse());
    }

    private PerformanceStatsResponse buildStats(List<PerformanceReview> reviews) {
        PerformanceStatsResponse stats = new PerformanceStatsResponse();
        if (reviews == null || reviews.isEmpty()) {
            stats.setAvgRating(0.0);
            stats.setCompletedReviews(0);
            stats.setGoalAchievementPct(0);
            stats.setOutstandingCount(0);
            return stats;
        }

        double ratingSum = 0.0;
        int ratingCount = 0;
        long totalGoals = 0L;
        long achievedGoals = 0L;
        int outstandingCount = 0;

        for (PerformanceReview p : reviews) {
            if (p.getRating() != null) {
                ratingSum += p.getRating();
                ratingCount++;
                if (p.getRating() >= 4.5) {
                    outstandingCount++;
                }
            }
            if (p.getTotalGoals() != null) {
                totalGoals += p.getTotalGoals();
            }
            if (p.getAchievedGoals() != null) {
                achievedGoals += p.getAchievedGoals();
            }
        }

        stats.setAvgRating(ratingCount > 0 ? Math.round((ratingSum / ratingCount) * 10.0) / 10.0 : 0.0);
        stats.setCompletedReviews(reviews.size());
        stats.setGoalAchievementPct(totalGoals > 0 ? (int) ((achievedGoals * 100) / totalGoals) : 0);
        stats.setOutstandingCount(outstandingCount);
        return stats;
    }
}
