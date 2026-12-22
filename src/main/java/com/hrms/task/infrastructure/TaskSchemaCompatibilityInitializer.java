package com.hrms.task.infrastructure;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;

/**
 * Idempotent, additive-only PostgreSQL v4 schema guard.
 * Ensures new v4 columns/tables exist when ddl-auto=none is configured,
 * without ever dropping tables or deleting existing records.
 */
@Slf4j
@Lazy(false)
@Component
@RequiredArgsConstructor
public class TaskSchemaCompatibilityInitializer {

    private final DataSource dataSource;
    private final JdbcTemplate jdbcTemplate;

    @EventListener(ApplicationReadyEvent.class)
    public void ensureV4AdditiveSchema() {
        try (Connection conn = dataSource.getConnection()) {
            String product = conn.getMetaData().getDatabaseProductName();
            if (product == null || !product.toLowerCase().contains("postgresql")) {
                return;
            }
        } catch (Exception ex) {
            log.debug("Skipping PostgreSQL v4 schema check: {}", ex.getMessage());
            return;
        }

        try {
            Integer missingCols = jdbcTemplate.queryForObject(
                    """
                    SELECT COUNT(*) FROM (
                        VALUES
                            ('tasks', 'approved_progress'),
                            ('tasks', 'reported_progress'),
                            ('tasks', 'weight'),
                            ('tasks', 'is_mandatory'),
                            ('tasks', 'reopened_count'),
                            ('tasks', 'completed_late'),
                            ('tasks', 'original_due_date'),
                            ('tasks', 'effective_due_date'),
                            ('task_assignments', 'approved_progress'),
                            ('task_assignments', 'allocation_weight'),
                            ('task_assignments', 'effective_due_date'),
                            ('task_submissions', 'quality_score'),
                            ('task_submissions', 'approved_progress_snapshot'),
                            ('task_submissions', 'tomorrow_plan'),
                            ('task_submissions', 'day_number'),
                            ('performance_reviews', 'composite_score'),
                            ('performance_reviews', 'is_finalized')
                    ) AS req(tbl, col)
                    WHERE NOT EXISTS (
                        SELECT 1 FROM information_schema.columns c
                        WHERE c.table_schema = current_schema()
                          AND c.table_name = req.tbl
                          AND c.column_name = req.col
                    )
                    """,
                    Integer.class
            );
            Integer missingTables = jdbcTemplate.queryForObject(
                    """
                    SELECT COUNT(*) FROM (
                        VALUES ('task_dependencies'), ('performance_scoring_policies'), ('performance_task_contributions'), ('task_deadline_extensions')
                    ) AS req(tbl)
                    WHERE NOT EXISTS (
                        SELECT 1 FROM information_schema.tables t
                        WHERE t.table_schema = current_schema()
                          AND t.table_name = req.tbl
                    )
                    """,
                    Integer.class
            );
            Integer nullVersions = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM tasks WHERE version IS NULL OR reported_progress IS NULL OR approved_progress IS NULL",
                    Integer.class
            );
            Integer nullChildFields = jdbcTemplate.queryForObject(
                    "SELECT (SELECT COUNT(*) FROM task_assignments WHERE version IS NULL OR reported_progress IS NULL OR approved_progress IS NULL OR allocation_weight IS NULL) + " +
                    "(SELECT COUNT(*) FROM task_submissions WHERE version IS NULL OR revision_no IS NULL OR is_draft IS NULL)",
                    Integer.class
            );
            Integer dupAssignments = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM task_assignments a WHERE a.is_active = TRUE AND EXISTS (" +
                    "SELECT 1 FROM task_assignments b WHERE b.task_id = a.task_id AND b.assignee_id = a.assignee_id AND b.is_active = TRUE " +
                    "AND (COALESCE(b.is_primary, FALSE) > COALESCE(a.is_primary, FALSE) OR (COALESCE(b.is_primary, FALSE) = COALESCE(a.is_primary, FALSE) AND b.id < a.id)))",
                    Integer.class
            );
            if ((missingCols == null || missingCols == 0)
                    && (missingTables == null || missingTables == 0)
                    && (nullVersions == null || nullVersions == 0)
                    && (nullChildFields == null || nullChildFields == 0)
                    && (dupAssignments == null || dupAssignments == 0)) {
                return;
            }

            List<String> statements = List.of(
                    """
                    CREATE TABLE IF NOT EXISTS task_dependencies (
                        id BIGSERIAL PRIMARY KEY,
                        task_id BIGINT NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
                        depends_on_task_id BIGINT NOT NULL REFERENCES tasks(id) ON DELETE CASCADE
                    )
                    """,
                    "ALTER TABLE tasks ADD COLUMN IF NOT EXISTS reported_progress INT NOT NULL DEFAULT 0",
                    "ALTER TABLE tasks ADD COLUMN IF NOT EXISTS approved_progress INT NOT NULL DEFAULT 0",
                    "ALTER TABLE tasks ADD COLUMN IF NOT EXISTS weight NUMERIC(6,2) NOT NULL DEFAULT 1.00",
                    "ALTER TABLE tasks ADD COLUMN IF NOT EXISTS is_mandatory BOOLEAN NOT NULL DEFAULT TRUE",
                    "ALTER TABLE tasks ADD COLUMN IF NOT EXISTS reopened_count INT NOT NULL DEFAULT 0",
                    "ALTER TABLE tasks ADD COLUMN IF NOT EXISTS last_reopened_at TIMESTAMP WITHOUT TIME ZONE",
                    "ALTER TABLE tasks ADD COLUMN IF NOT EXISTS cancelled_at TIMESTAMP WITHOUT TIME ZONE",
                    "ALTER TABLE tasks ADD COLUMN IF NOT EXISTS cancel_reason VARCHAR(500)",
                    "ALTER TABLE tasks ADD COLUMN IF NOT EXISTS completed_late BOOLEAN NOT NULL DEFAULT FALSE",
                    "ALTER TABLE tasks ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0",
                    "UPDATE tasks SET version = COALESCE(version, 0), reported_progress = COALESCE(reported_progress, COALESCE(progress, 0), 0), approved_progress = COALESCE(approved_progress, CASE WHEN status = 'COMPLETED' THEN 100 ELSE COALESCE(progress, 0) END, 0), reopened_count = COALESCE(reopened_count, 0), completed_late = COALESCE(completed_late, FALSE), is_mandatory = COALESCE(is_mandatory, TRUE) WHERE version IS NULL OR reported_progress IS NULL OR approved_progress IS NULL",
                    "UPDATE tasks SET approved_progress = CASE WHEN status = 'COMPLETED' THEN 100 ELSE GREATEST(0, LEAST(100, COALESCE(progress, 0))) END, reported_progress = GREATEST(0, LEAST(100, COALESCE(progress, 0))) WHERE approved_progress = 0 AND (COALESCE(progress, 0) > 0 OR status = 'COMPLETED')",
                    "ALTER TABLE task_assignments ADD COLUMN IF NOT EXISTS reported_progress INT NOT NULL DEFAULT 0",
                    "ALTER TABLE task_assignments ADD COLUMN IF NOT EXISTS approved_progress INT NOT NULL DEFAULT 0",
                    "ALTER TABLE task_assignments ADD COLUMN IF NOT EXISTS allocation_weight NUMERIC(5,2) NOT NULL DEFAULT 100.00",
                    "ALTER TABLE task_assignments ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0",
                    "UPDATE task_assignments SET approved_progress = GREATEST(0, LEAST(100, COALESCE(progress_percent, 0))), reported_progress = GREATEST(0, LEAST(100, COALESCE(progress_percent, 0))) WHERE approved_progress = 0 AND COALESCE(progress_percent, 0) > 0",
                    "UPDATE task_assignments SET version = COALESCE(version, 0), reported_progress = COALESCE(reported_progress, COALESCE(progress_percent, 0), 0), approved_progress = COALESCE(approved_progress, COALESCE(progress_percent, 0), 0), allocation_weight = COALESCE(allocation_weight, 100.00) WHERE version IS NULL OR reported_progress IS NULL OR approved_progress IS NULL OR allocation_weight IS NULL",
                    "UPDATE task_assignments a SET is_active = FALSE WHERE is_active = TRUE AND EXISTS (SELECT 1 FROM task_assignments b WHERE b.task_id = a.task_id AND b.assignee_id = a.assignee_id AND b.is_active = TRUE AND (COALESCE(b.is_primary, FALSE) > COALESCE(a.is_primary, FALSE) OR (COALESCE(b.is_primary, FALSE) = COALESCE(a.is_primary, FALSE) AND b.id < a.id)))",
                    "ALTER TABLE task_submissions ADD COLUMN IF NOT EXISTS quality_rating VARCHAR(20)",
                    "ALTER TABLE task_submissions ADD COLUMN IF NOT EXISTS quality_score INT",
                    "ALTER TABLE task_submissions ADD COLUMN IF NOT EXISTS approved_progress_snapshot INT",
                    "ALTER TABLE task_submissions ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0",
                    "UPDATE task_submissions SET version = COALESCE(version, 0), revision_no = COALESCE(revision_no, 1), is_draft = COALESCE(is_draft, FALSE) WHERE version IS NULL OR revision_no IS NULL OR is_draft IS NULL",
                    """
                    CREATE TABLE IF NOT EXISTS performance_scoring_policies (
                        id BIGSERIAL PRIMARY KEY,
                        name VARCHAR(120) NOT NULL,
                        status VARCHAR(30) NOT NULL DEFAULT 'DRAFT',
                        is_official BOOLEAN NOT NULL DEFAULT FALSE,
                        weight_task_completion NUMERIC(5,2) NOT NULL DEFAULT 35.00,
                        weight_on_time_delivery NUMERIC(5,2) NOT NULL DEFAULT 25.00,
                        weight_manager_quality NUMERIC(5,2) NOT NULL DEFAULT 20.00,
                        weight_reporting_consistency NUMERIC(5,2) NOT NULL DEFAULT 10.00,
                        weight_approved_progress NUMERIC(5,2) NOT NULL DEFAULT 10.00,
                        created_by_id BIGINT REFERENCES employees(id),
                        approved_by_id BIGINT REFERENCES employees(id),
                        approved_at TIMESTAMP WITHOUT TIME ZONE,
                        created_at TIMESTAMP WITHOUT TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP WITHOUT TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """,
                    """
                    INSERT INTO performance_scoring_policies (
                        name, status, is_official,
                        weight_task_completion, weight_on_time_delivery, weight_manager_quality,
                        weight_reporting_consistency, weight_approved_progress
                    )
                    SELECT 'Proposed Task-Integrated Scoring Policy (Draft)', 'DRAFT', FALSE, 35.00, 25.00, 20.00, 10.00, 10.00
                    WHERE NOT EXISTS (SELECT 1 FROM performance_scoring_policies)
                    """,
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS reviewer_id BIGINT REFERENCES employees(id)",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS period_start DATE",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS period_end DATE",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS scoring_policy_id BIGINT REFERENCES performance_scoring_policies(id)",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS is_finalized BOOLEAN NOT NULL DEFAULT FALSE",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS finalized_at TIMESTAMP WITHOUT TIME ZONE",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS finalized_by_id BIGINT REFERENCES employees(id)",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS total_assigned_tasks INT NOT NULL DEFAULT 0",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS eligible_tasks INT NOT NULL DEFAULT 0",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS completed_tasks INT NOT NULL DEFAULT 0",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS pending_tasks INT NOT NULL DEFAULT 0",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS overdue_tasks INT NOT NULL DEFAULT 0",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS on_time_completed_tasks INT NOT NULL DEFAULT 0",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS late_completed_tasks INT NOT NULL DEFAULT 0",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS task_completion_rate NUMERIC(5,2)",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS on_time_delivery_rate NUMERIC(5,2)",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS avg_approved_progress NUMERIC(5,2)",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS report_approval_rate NUMERIC(5,2)",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS reporting_consistency_rate NUMERIC(5,2)",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS daily_reports_submitted INT NOT NULL DEFAULT 0",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS daily_reports_approved INT NOT NULL DEFAULT 0",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS revision_requests_count INT NOT NULL DEFAULT 0",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS manager_quality_rating NUMERIC(4,2)",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS actual_hours NUMERIC(8,2) NOT NULL DEFAULT 0",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS estimated_hours NUMERIC(8,2) NOT NULL DEFAULT 0",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS composite_score NUMERIC(5,2)",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS calculation_status VARCHAR(40) NOT NULL DEFAULT 'PENDING_DATA'",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS manager_feedback TEXT",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS updated_at TIMESTAMP WITHOUT TIME ZONE",
                    "ALTER TABLE performance_reviews ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0",
                    """
                    CREATE TABLE IF NOT EXISTS performance_task_contributions (
                        id BIGSERIAL PRIMARY KEY,
                        performance_review_id BIGINT NOT NULL REFERENCES performance_reviews(id) ON DELETE CASCADE,
                        employee_id BIGINT NOT NULL REFERENCES employees(id),
                        task_id BIGINT NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
                        assignment_id BIGINT REFERENCES task_assignments(id) ON DELETE SET NULL,
                        task_status VARCHAR(40) NOT NULL,
                        approved_progress INT NOT NULL DEFAULT 0,
                        allocation_weight NUMERIC(5,2) NOT NULL DEFAULT 100.00,
                        completed_on_time BOOLEAN,
                        completed_late BOOLEAN NOT NULL DEFAULT FALSE,
                        due_date TIMESTAMP WITHOUT TIME ZONE,
                        completed_at TIMESTAMP WITHOUT TIME ZONE,
                        actual_hours NUMERIC(8,2) NOT NULL DEFAULT 0,
                        estimated_hours NUMERIC(8,2) NOT NULL DEFAULT 0,
                        approved_reports_count INT NOT NULL DEFAULT 0,
                        rejected_reports_count INT NOT NULL DEFAULT 0,
                        avg_quality_score NUMERIC(4,2),
                        created_at TIMESTAMP WITHOUT TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP WITHOUT TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        CONSTRAINT uk_ptc_review_task_emp UNIQUE (performance_review_id, task_id, employee_id)
                    )
                    """,
                    "ALTER TABLE tasks ADD COLUMN IF NOT EXISTS original_due_date TIMESTAMP WITHOUT TIME ZONE",
                    "ALTER TABLE tasks ADD COLUMN IF NOT EXISTS effective_due_date TIMESTAMP WITHOUT TIME ZONE",
                    "ALTER TABLE tasks ADD COLUMN IF NOT EXISTS planned_working_hours DOUBLE PRECISION",
                    "ALTER TABLE tasks ADD COLUMN IF NOT EXISTS leave_extension_hours DOUBLE PRECISION DEFAULT 0",
                    "ALTER TABLE tasks ADD COLUMN IF NOT EXISTS actual_completion_date TIMESTAMP WITHOUT TIME ZONE",
                    "ALTER TABLE tasks ADD COLUMN IF NOT EXISTS extension_reason VARCHAR(500)",
                    "ALTER TABLE tasks ADD COLUMN IF NOT EXISTS extended_by BIGINT REFERENCES employees(id)",
                    "ALTER TABLE tasks ADD COLUMN IF NOT EXISTS extended_at TIMESTAMP WITHOUT TIME ZONE",
                    "UPDATE tasks SET original_due_date = COALESCE(original_due_date, due_date), effective_due_date = COALESCE(effective_due_date, due_date), leave_extension_hours = COALESCE(leave_extension_hours, 0), actual_completion_date = COALESCE(actual_completion_date, completed_at) WHERE original_due_date IS NULL OR effective_due_date IS NULL",
                    "ALTER TABLE task_assignments ADD COLUMN IF NOT EXISTS original_due_date TIMESTAMP WITHOUT TIME ZONE",
                    "ALTER TABLE task_assignments ADD COLUMN IF NOT EXISTS effective_due_date TIMESTAMP WITHOUT TIME ZONE",
                    "ALTER TABLE task_assignments ADD COLUMN IF NOT EXISTS planned_working_hours DOUBLE PRECISION",
                    "ALTER TABLE task_assignments ADD COLUMN IF NOT EXISTS leave_extension_hours DOUBLE PRECISION DEFAULT 0",
                    "ALTER TABLE task_assignments ADD COLUMN IF NOT EXISTS extension_reason VARCHAR(500)",
                    "ALTER TABLE task_assignments ADD COLUMN IF NOT EXISTS extended_at TIMESTAMP WITHOUT TIME ZONE",
                    "ALTER TABLE task_submissions ADD COLUMN IF NOT EXISTS tomorrow_plan VARCHAR(1000)",
                    "ALTER TABLE task_submissions ADD COLUMN IF NOT EXISTS day_number INT",
                    """
                    CREATE TABLE IF NOT EXISTS task_deadline_extensions (
                        id BIGSERIAL PRIMARY KEY,
                        task_id BIGINT NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
                        assignment_id BIGINT REFERENCES task_assignments(id) ON DELETE SET NULL,
                        employee_id BIGINT NOT NULL REFERENCES employees(id),
                        leave_request_id BIGINT REFERENCES leave_request(id) ON DELETE SET NULL,
                        previous_due_date TIMESTAMP WITHOUT TIME ZONE,
                        revised_due_date TIMESTAMP WITHOUT TIME ZONE NOT NULL,
                        extension_hours DOUBLE PRECISION NOT NULL DEFAULT 0,
                        extension_days DOUBLE PRECISION DEFAULT 0,
                        extension_type VARCHAR(40) NOT NULL DEFAULT 'POST_APPROVAL_LEAVE',
                        approval_status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
                        reason VARCHAR(500),
                        approved_by_id BIGINT REFERENCES employees(id),
                        approved_at TIMESTAMP WITHOUT TIME ZONE,
                        created_at TIMESTAMP WITHOUT TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP WITHOUT TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        version BIGINT NOT NULL DEFAULT 0
                    )
                    """,
                    "CREATE INDEX IF NOT EXISTS idx_tde_task_created ON task_deadline_extensions (task_id, created_at DESC)",
                    "CREATE INDEX IF NOT EXISTS idx_tde_status_emp ON task_deadline_extensions (approval_status, employee_id, created_at DESC)",
                    "CREATE UNIQUE INDEX IF NOT EXISTS uq_tde_task_emp_leave_active ON task_deadline_extensions (task_id, employee_id, leave_request_id) WHERE leave_request_id IS NOT NULL AND approval_status IN ('PENDING', 'APPLIED', 'AUTO_APPLIED')"
            );
            for (String sql : statements) {
                jdbcTemplate.execute(sql);
            }
            log.info("Applied additive PostgreSQL v4 Task & Performance schema columns/tables safely.");
        } catch (Exception ex) {
            log.warn("Could not auto-apply v4 additive schema check (run migration_task_performance_v4.sql manually): {}", ex.getMessage());
        }
    }
}
