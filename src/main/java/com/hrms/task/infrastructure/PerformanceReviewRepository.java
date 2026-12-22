package com.hrms.task.infrastructure;



import com.hrms.task.domain.PerformanceReview;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface PerformanceReviewRepository extends JpaRepository<PerformanceReview, Long> {

    List<PerformanceReview> findByIsDeletedFalse();

    @Query("SELECT p FROM PerformanceReview p " +
           "JOIN FETCH p.employee e " +
           "LEFT JOIN FETCH e.department " +
           "LEFT JOIN FETCH e.manager " +
           "WHERE p.isDeleted = false OR p.isDeleted IS NULL")
    List<PerformanceReview> findActiveWithEmployee();

    List<PerformanceReview> findByReviewCycleAndIsDeletedFalse(String reviewCycle);

    // top performers by rating descending
    List<PerformanceReview> findTop3ByIsDeletedFalseOrderByRatingDesc();

    // for stats: avg rating
    @Query("SELECT AVG(p.rating) FROM PerformanceReview p WHERE p.isDeleted = false")
    Double findAvgRating();

    // employees with rating >= threshold
    @Query("SELECT COUNT(p) FROM PerformanceReview p WHERE p.rating >= :threshold AND p.isDeleted = false")
    Integer countByRatingGreaterThanEqual(@Param("threshold") Double threshold);

    // total achieved vs total goals across all reviews
    @Query("SELECT SUM(p.achievedGoals), SUM(p.totalGoals) FROM PerformanceReview p WHERE p.isDeleted = false")
    Object[] sumGoals();

    @Query("""
        SELECT
            AVG(p.rating),
            SUM(CASE WHEN p.status IN ('Outstanding','Excellent','Great','Good','Satisfactory') THEN 1 ELSE 0 END),
            COUNT(p),
            SUM(CASE WHEN p.status = 'Outstanding' THEN 1 ELSE 0 END)
        FROM PerformanceReview p
        WHERE p.isDeleted = false OR p.isDeleted IS NULL
    """)
    Object[] aggregateStats();

    @Query("SELECT p FROM PerformanceReview p " +
           "JOIN FETCH p.employee e " +
           "LEFT JOIN FETCH e.department " +
           "WHERE (p.isDeleted = false OR p.isDeleted IS NULL) " +
           "ORDER BY p.reviewedAt DESC NULLS LAST, p.id DESC")
    List<PerformanceReview> findTopActiveOrderByReviewedAtDesc(Pageable pageable);

    // Top 3 performers
    List<PerformanceReview> findTop3ByOrderByRatingDesc();

    // Rating distribution (label, count)
    @Query("""
        SELECT p.status, COUNT(p)
        FROM PerformanceReview p
        WHERE p.isDeleted = false OR p.isDeleted IS NULL
        GROUP BY p.status
        ORDER BY AVG(p.rating) DESC
    """)
    List<Object[]> ratingDistribution();

    @Query("SELECT p FROM PerformanceReview p " +
           "JOIN FETCH p.employee e " +
           "LEFT JOIN FETCH e.department " +
           "WHERE e.id = :employeeId AND (p.isDeleted = false OR p.isDeleted IS NULL) " +
           "ORDER BY p.reviewedAt DESC NULLS LAST, p.id DESC")
    List<PerformanceReview> findActiveByEmployeeId(@Param("employeeId") Long employeeId);

    @Query("SELECT p FROM PerformanceReview p " +
           "WHERE p.employee.id = :employeeId AND p.reviewCycle = :reviewCycle " +
           "AND (p.isDeleted = false OR p.isDeleted IS NULL)")
    java.util.Optional<PerformanceReview> findActiveByEmployeeIdAndReviewCycle(
            @Param("employeeId") Long employeeId, @Param("reviewCycle") String reviewCycle);
}
