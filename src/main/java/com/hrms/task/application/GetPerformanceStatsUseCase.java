package com.hrms.task.application;

import com.hrms.task.domain.PerformanceReview;
import com.hrms.task.dto.PerformanceStatsResponse;
import com.hrms.task.infrastructure.PerformanceReviewRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    @Transactional(readOnly = true)
    public PerformanceStatsResponse execute(String userEmail) {
        if (listUseCase == null) {
            return execute();
        }
        List<PerformanceReview> reviews = listUseCase.findScopedReviews(userEmail);
        return buildStats(reviews);
    }

    @Transactional(readOnly = true)
    public PerformanceStatsResponse execute() {
        return buildStats(repo.findByIsDeletedFalse());
    }

    private PerformanceStatsResponse buildStats(List<PerformanceReview> reviews) {
        PerformanceStatsResponse stats = new PerformanceStatsResponse();
        if (reviews == null || reviews.isEmpty()) {
            stats.setAvgRating(null);
            stats.setCompletedReviews(0);
            stats.setGoalAchievementPct(0);
            stats.setOutstandingCount(0);
            stats.setHasEvaluationData(false);
            stats.setTotalEligibleTasks(0);
            stats.setTotalCompletedTasks(0);
            stats.setTotalOverdueTasks(0);
            return stats;
        }

        double ratingSum = 0.0;
        int ratingCount = 0;
        long totalGoals = 0L;
        long achievedGoals = 0L;
        int outstandingCount = 0;
        int totalEligibleTasks = 0;
        int totalCompletedTasks = 0;
        int totalOverdueTasks = 0;

        double compRateSum = 0; int compRateCnt = 0;
        double onTimeSum = 0; int onTimeCnt = 0;
        double progSum = 0; int progCnt = 0;
        double repAppSum = 0; int repAppCnt = 0;
        double repConsSum = 0; int repConsCnt = 0;

        for (PerformanceReview p : reviews) {
            if (p.getRating() != null) {
                ratingSum += p.getRating();
                ratingCount++;
                if (p.getRating() >= 4.5) {
                    outstandingCount++;
                }
            }
            if (p.getTotalGoals() != null) totalGoals += p.getTotalGoals();
            if (p.getAchievedGoals() != null) achievedGoals += p.getAchievedGoals();
            if (p.getEligibleTasks() != null) totalEligibleTasks += p.getEligibleTasks();
            if (p.getCompletedTasks() != null) totalCompletedTasks += p.getCompletedTasks();
            if (p.getOverdueTasks() != null) totalOverdueTasks += p.getOverdueTasks();

            if (p.getTaskCompletionRate() != null) { compRateSum += p.getTaskCompletionRate().doubleValue(); compRateCnt++; }
            if (p.getOnTimeDeliveryRate() != null) { onTimeSum += p.getOnTimeDeliveryRate().doubleValue(); onTimeCnt++; }
            if (p.getAvgApprovedProgress() != null) { progSum += p.getAvgApprovedProgress().doubleValue(); progCnt++; }
            if (p.getReportApprovalRate() != null) { repAppSum += p.getReportApprovalRate().doubleValue(); repAppCnt++; }
            if (p.getReportingConsistencyRate() != null) { repConsSum += p.getReportingConsistencyRate().doubleValue(); repConsCnt++; }
        }

        stats.setAvgRating(ratingCount > 0 ? Math.round((ratingSum / ratingCount) * 10.0) / 10.0 : null);
        stats.setCompletedReviews(reviews.size());
        stats.setGoalAchievementPct(totalGoals > 0 ? (int) ((achievedGoals * 100) / totalGoals) : 0);
        stats.setOutstandingCount(outstandingCount);
        stats.setHasEvaluationData(ratingCount > 0 || totalEligibleTasks > 0);
        stats.setTotalEligibleTasks(totalEligibleTasks);
        stats.setTotalCompletedTasks(totalCompletedTasks);
        stats.setTotalOverdueTasks(totalOverdueTasks);
        stats.setAvgCompletionRate(compRateCnt > 0 ? round2(compRateSum / compRateCnt) : null);
        stats.setAvgOnTimeDeliveryRate(onTimeCnt > 0 ? round2(onTimeSum / onTimeCnt) : null);
        stats.setAvgApprovedProgress(progCnt > 0 ? round2(progSum / progCnt) : null);
        stats.setAvgReportApprovalRate(repAppCnt > 0 ? round2(repAppSum / repAppCnt) : null);
        stats.setAvgReportingConsistencyRate(repConsCnt > 0 ? round2(repConsSum / repConsCnt) : null);
        return stats;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
