package com.hrms.task.infrastructure;

import com.hrms.task.domain.Task;
import com.hrms.task.domain.TaskSubmission;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TaskSubmissionRepository extends JpaRepository<TaskSubmission, Long> {

    List<TaskSubmission> findByTaskOrderBySubmittedAtDesc(Task task);

    List<TaskSubmission> findBySubmittedByIdAndSubmissionDateBetween(
            Long employeeId, LocalDate from, LocalDate to);

    List<TaskSubmission> findBySubmittedByIdInAndSubmissionDateBetween(
            Collection<Long> employeeIds, LocalDate from, LocalDate to);

    @Query("SELECT s FROM TaskSubmission s WHERE s.submittedBy.id = :employeeId " +
           "AND COALESCE(s.workDate, s.submissionDate) BETWEEN :from AND :to " +
           "AND (s.isDraft = false OR s.isDraft IS NULL) " +
           "AND (s.task.isDeleted = false OR s.task.isDeleted IS NULL)")
    List<TaskSubmission> findActiveBySubmittedByIdAndSubmissionDateBetween(
            @Param("employeeId") Long employeeId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("SELECT s FROM TaskSubmission s WHERE s.submittedBy.id IN :employeeIds " +
           "AND COALESCE(s.workDate, s.submissionDate) BETWEEN :from AND :to " +
           "AND (s.isDraft = false OR s.isDraft IS NULL) " +
           "AND (s.task.isDeleted = false OR s.task.isDeleted IS NULL)")
    List<TaskSubmission> findActiveBySubmittedByIdInAndSubmissionDateBetween(
            @Param("employeeIds") Collection<Long> employeeIds, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("SELECT s.task.id, " +
           "COUNT(s), " +
           "SUM(CASE WHEN s.status = com.hrms.task.domain.SubmissionStatus.SUBMITTED THEN 1 ELSE 0 END), " +
           "SUM(CASE WHEN s.status = com.hrms.task.domain.SubmissionStatus.APPROVED THEN 1 ELSE 0 END), " +
           "SUM(CASE WHEN s.status = com.hrms.task.domain.SubmissionStatus.REJECTED THEN 1 ELSE 0 END) " +
           "FROM TaskSubmission s " +
           "WHERE s.task.id IN :taskIds AND (s.isDraft = false OR s.isDraft IS NULL) " +
           "GROUP BY s.task.id")
    List<Object[]> aggregateReportCountsByTaskIds(@Param("taskIds") Collection<Long> taskIds);

    @Query("SELECT s FROM TaskSubmission s " +
           "WHERE s.task.id IN :taskIds AND (s.isDraft = false OR s.isDraft IS NULL) " +
           "ORDER BY COALESCE(s.workDate, s.submissionDate) DESC, s.id DESC")
    List<TaskSubmission> findNonDraftByTaskIds(@Param("taskIds") Collection<Long> taskIds);

    @Query("SELECT s FROM TaskSubmission s " +
           "WHERE s.task.id IN :taskIds " +
           "AND (s.isDraft = false OR s.isDraft IS NULL) " +
           "AND COALESCE(s.workDate, s.submissionDate) BETWEEN :from AND :to")
    List<TaskSubmission> findNonDraftByTaskIdsAndDateBetween(
            @Param("taskIds") Collection<Long> taskIds, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("SELECT COUNT(s), " +
           "SUM(CASE WHEN s.status = com.hrms.task.domain.SubmissionStatus.SUBMITTED THEN 1 ELSE 0 END), " +
           "SUM(CASE WHEN s.status = com.hrms.task.domain.SubmissionStatus.APPROVED THEN 1 ELSE 0 END), " +
           "SUM(CASE WHEN s.status = com.hrms.task.domain.SubmissionStatus.REJECTED THEN 1 ELSE 0 END) " +
           "FROM TaskSubmission s " +
           "WHERE s.task.id IN :taskIds AND (s.isDraft = false OR s.isDraft IS NULL)")
    Object[] countDetailedReportMetricsByTaskIds(@Param("taskIds") Collection<Long> taskIds);

    @Query("SELECT s FROM TaskSubmission s JOIN FETCH s.task t LEFT JOIN FETCH s.submittedBy LEFT JOIN FETCH s.reviewedBy " +
           "WHERE (t.isDeleted = false OR t.isDeleted IS NULL) " +
           "AND (s.finalSubmission = false OR s.finalSubmission IS NULL) " +
           "ORDER BY COALESCE(s.workDate, s.submissionDate) DESC, COALESCE(s.revisionNo, 1) DESC, s.id DESC")
    List<TaskSubmission> findAllActiveDailyReports();

    @Query("SELECT s FROM TaskSubmission s " +
           "JOIN FETCH s.task t " +
           "LEFT JOIN FETCH t.assignedBy " +
           "LEFT JOIN FETCH t.assignedTo " +
           "LEFT JOIN FETCH s.submittedBy " +
           "LEFT JOIN FETCH s.reviewedBy " +
           "WHERE (t.isDeleted = false OR t.isDeleted IS NULL) " +
           "ORDER BY COALESCE(s.submittedAt, s.createdAt) DESC, s.id DESC")
    List<TaskSubmission> findAllActiveSubmissionsWithDetails();

    @Query("SELECT COUNT(s), SUM(CASE WHEN s.status = com.hrms.task.domain.SubmissionStatus.SUBMITTED THEN 1 ELSE 0 END) " +
           "FROM TaskSubmission s " +
           "WHERE s.task.id IN :taskIds AND (s.isDraft = false OR s.isDraft IS NULL)")
    Object[] countReportMetricsByTaskIds(@Param("taskIds") Collection<Long> taskIds);

    @Query("SELECT s FROM TaskSubmission s JOIN FETCH s.task t LEFT JOIN FETCH s.submittedBy " +
           "WHERE s.id IN :ids")
    List<TaskSubmission> findAllWithTaskByIdIn(@Param("ids") Collection<Long> ids);

    @Query("SELECT s FROM TaskSubmission s WHERE s.task.id IN :taskIds")
    List<TaskSubmission> findByTaskIdIn(@Param("taskIds") Collection<Long> taskIds);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE TaskSubmission s SET s.parentSubmissionId = NULL WHERE s.parentSubmissionId IN :ids")
    int clearParentSubmissionRefs(@Param("ids") Collection<Long> ids);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM TaskSubmission s WHERE s.id IN :ids")
    int deleteByIdInPhysical(@Param("ids") Collection<Long> ids);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM TaskSubmission s WHERE s.task.id IN :taskIds")
    int deleteByTaskIdInPhysical(@Param("taskIds") Collection<Long> taskIds);

    @Query("SELECT s FROM TaskSubmission s WHERE s.task.id = :taskId AND (s.finalSubmission = false OR s.finalSubmission IS NULL) " +
           "ORDER BY COALESCE(s.workDate, s.submissionDate) DESC, COALESCE(s.revisionNo, 1) DESC, s.id DESC")
    List<TaskSubmission> findDailyReportsByTaskId(@Param("taskId") Long taskId);

    @Query("SELECT s FROM TaskSubmission s WHERE s.task.id = :taskId AND s.submittedBy.id = :employeeId " +
           "AND (s.finalSubmission = false OR s.finalSubmission IS NULL) " +
           "AND COALESCE(s.workDate, s.submissionDate) = :workDate " +
           "ORDER BY COALESCE(s.revisionNo, 1) DESC, s.id DESC")
    List<TaskSubmission> findDailyReportsForEmployeeAndDate(
            @Param("taskId") Long taskId,
            @Param("employeeId") Long employeeId,
            @Param("workDate") LocalDate workDate);

    Optional<TaskSubmission> findTopByTask_IdAndSubmittedBy_IdAndFinalSubmissionFalseOrderByRevisionNoDescIdDesc(
            Long taskId, Long employeeId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM TaskSubmission s WHERE s.id = :id")
    Optional<TaskSubmission> findByIdForUpdate(@Param("id") Long id);

    @Query("SELECT s FROM TaskSubmission s " +
           "JOIN FETCH s.task t " +
           "LEFT JOIN FETCH s.submittedBy " +
           "LEFT JOIN FETCH s.reviewedBy " +
           "WHERE s.submittedBy.id = :employeeId " +
           "AND (t.isDeleted = false OR t.isDeleted IS NULL) " +
           "ORDER BY COALESCE(s.workDate, s.submissionDate) DESC, COALESCE(s.revisionNo, 1) DESC, s.id DESC")
    List<TaskSubmission> findAllActiveBySubmittedById(@Param("employeeId") Long employeeId);

    @Query("SELECT s FROM TaskSubmission s " +
           "JOIN FETCH s.task t " +
           "LEFT JOIN FETCH s.submittedBy " +
           "LEFT JOIN FETCH s.reviewedBy " +
           "WHERE s.submittedBy.id IN :employeeIds " +
           "AND (t.isDeleted = false OR t.isDeleted IS NULL) " +
           "ORDER BY COALESCE(s.workDate, s.submissionDate) DESC, COALESCE(s.revisionNo, 1) DESC, s.id DESC")
    List<TaskSubmission> findAllActiveBySubmittedByIdIn(@Param("employeeIds") Collection<Long> employeeIds);
}
