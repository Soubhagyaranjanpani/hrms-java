package com.hrms.task.infrastructure;

import com.hrms.task.domain.PerformanceTaskContribution;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface PerformanceTaskContributionRepository extends JpaRepository<PerformanceTaskContribution, Long> {

    List<PerformanceTaskContribution> findByPerformanceReview_Id(Long reviewId);

    @Query("SELECT c FROM PerformanceTaskContribution c " +
           "JOIN FETCH c.task t " +
           "WHERE c.performanceReview.id = :reviewId " +
           "ORDER BY t.id DESC")
    List<PerformanceTaskContribution> findByPerformanceReviewIdWithTask(@Param("reviewId") Long reviewId);

    @Query("SELECT c FROM PerformanceTaskContribution c " +
           "JOIN FETCH c.task t " +
           "WHERE c.performanceReview.id IN :reviewIds " +
           "ORDER BY c.performanceReview.id, t.id DESC")
    List<PerformanceTaskContribution> findByPerformanceReviewIdInWithTask(@Param("reviewIds") Collection<Long> reviewIds);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM PerformanceTaskContribution c WHERE c.performanceReview.id = :reviewId")
    int deleteByPerformanceReviewId(@Param("reviewId") Long reviewId);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM PerformanceTaskContribution c WHERE c.task.id IN :taskIds")
    int deleteByTaskIdIn(@Param("taskIds") Collection<Long> taskIds);
}
