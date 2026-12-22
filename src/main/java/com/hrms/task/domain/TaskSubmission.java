package com.hrms.task.domain;

import com.hrms.employee.domain.Employee;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** Work/progress submission or daily work report (with optional proof) made by the assignee. */
@Entity
@Getter
@Setter
@Table(name = "task_submissions")
public class TaskSubmission {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "task_id")
    private Task task;

    @ManyToOne
    @JoinColumn(name = "submitted_by_id")
    private Employee submittedBy;

    @Column(length = 2000)
    private String note;

    private String proofLink;
    private String proofFileName;
    private String proofFilePath;

    private Integer progressPercent;
    private Double hoursSpent;

    private Boolean finalSubmission = false;
    private Boolean late = false;

    private LocalDate submissionDate;
    private LocalDateTime submittedAt;

    @Enumerated(EnumType.STRING)
    private SubmissionStatus status = SubmissionStatus.SUBMITTED;

    @ManyToOne
    @JoinColumn(name = "reviewed_by_id")
    private Employee reviewedBy;

    @Column(length = 1000)
    private String reviewComment;

    private LocalDateTime reviewedAt;

    // Daily reporting & revision fields (already present in PostgreSQL task_submissions)
    private LocalDate workDate;
    private String plannedWork;
    private String completedWork;
    private String remainingWork;
    private String blockers;
    @Column(name = "tomorrow_plan", length = 1000)
    private String tomorrowPlan;
    @Column(name = "day_number")
    private Integer dayNumber;
    private String remarks;

    @Column(name = "is_draft")
    private Boolean isDraft = false;

    @Column(name = "revision_no")
    private Integer revisionNo = 1;

    @Column(name = "parent_submission_id")
    private Long parentSubmissionId;

    @Column(name = "assignment_id")
    private Long assignmentId;

    @Column(name = "quality_rating", length = 20)
    private String qualityRating;

    @Column(name = "quality_score")
    private Integer qualityScore;

    @Column(name = "approved_progress_snapshot")
    private Integer approvedProgressSnapshot;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    @Version
    private Long version = 0L;
}
