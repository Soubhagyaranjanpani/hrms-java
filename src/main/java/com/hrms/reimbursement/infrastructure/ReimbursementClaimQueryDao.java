package com.hrms.reimbursement.infrastructure;

import com.hrms.reimbursement.domain.ClaimApprovalTab;
import com.hrms.reimbursement.domain.ClaimCategory;
import com.hrms.reimbursement.domain.ClaimPayoutMode;
import com.hrms.reimbursement.domain.ClaimStatus;
import com.hrms.reimbursement.domain.ReimbursementClaim;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds every list, report and export query of the module. The conditions change with every request,
 * so the SQL is assembled here with named parameters (never by joining user text into SQL).
 *
 * Status, category and payout mode are compared with cast(... as text) because Postgres will not compare
 * an enum column with a varchar parameter.
 */
@Repository
public class ReimbursementClaimQueryDao {

    private static final String NEWEST_FIRST = "c.claim_id desc";
    private static final String OLDEST_FIRST = "c.claim_id asc";

    /**
     * Who is asking and what they may see on the Approvals page.
     * seeAll = Admin, HR or Finance. teamCodes = employees who report to the viewer.
     */
    public record ApprovalScope(String viewerCode, boolean seeAll, boolean admin, boolean finance,
                                boolean allowSelfApproval, List<String> teamCodes) {
    }

    /** Optional free-text search. All parts are optional. */
    public record ApprovalSearch(String likeText, Long claimId, List<String> employeeCodes) {
        public static ApprovalSearch none() {
            return new ApprovalSearch(null, null, List.of());
        }

        boolean isEmpty() {
            return likeText == null && claimId == null && (employeeCodes == null || employeeCodes.isEmpty());
        }
    }

    @PersistenceContext
    private EntityManager entityManager;

    // ---------- employee ----------

    /** One employee's own claims, newest first, with optional filters on submitted_on. */
    public Page<ReimbursementClaim> findMine(String ownerCode, ClaimStatus status, ClaimCategory category,
                                             LocalDate from, LocalDate to, Pageable pageable) {
        Map<String, Object> params = new HashMap<>();
        StringBuilder where = new StringBuilder(" where 1 = 1");
        appendFilters(where, params, ownerCode, status, category, "c.submitted_on", from, to);
        return page(where.toString(), params, pageable, NEWEST_FIRST);
    }

    // ---------- approvals ----------

    public Page<ReimbursementClaim> findForApproval(ApprovalScope scope, ClaimApprovalTab tab,
                                                    ApprovalSearch search, Pageable pageable) {
        Map<String, Object> params = new HashMap<>();
        String where = buildApprovalWhere(scope, tab, search, params);
        return page(where, params, pageable, NEWEST_FIRST);
    }

    /** Number shown on a tab (search is not applied to tab counts). */
    public long countForApproval(ApprovalScope scope, ClaimApprovalTab tab) {
        Map<String, Object> params = new HashMap<>();
        String where = buildApprovalWhere(scope, tab, ApprovalSearch.none(), params);
        return count(where, params);
    }

    // ---------- payouts ----------

    /**
     * Payout list (finance view). status is Paid or Approved; the date filter uses payout_date for Paid
     * claims and submitted_on for Approved ones (they have no payout date yet).
     */
    public Page<ReimbursementClaim> findPayouts(ClaimStatus status, ClaimPayoutMode mode,
                                                LocalDate from, LocalDate to, Pageable pageable) {
        Map<String, Object> params = new HashMap<>();
        StringBuilder where = new StringBuilder(" where 1 = 1");
        String dateColumn = status == ClaimStatus.PAID ? "c.payout_date" : "c.submitted_on";
        appendFilters(where, params, null, status, null, dateColumn, from, to);
        if (mode != null) {
            where.append(" and cast(c.payout_mode as text) = :mode");
            params.put("mode", mode.getLabel());
        }
        return page(where.toString(), params, pageable, NEWEST_FIRST);
    }

    /** Approved claims that Finance chose to pay through payroll and that are not paid yet. Oldest first. */
    public Page<ReimbursementClaim> findPayrollPending(Pageable pageable) {
        String where = " where cast(c.status as text) = 'Approved' and cast(c.payout_mode as text) = 'Payroll'";
        return page(where, new HashMap<>(), pageable, OLDEST_FIRST);
    }

    // ---------- reports ----------

    /** Claims for the export. ownerCode null = every employee. At most maxRows rows, newest first. */
    public List<ReimbursementClaim> findForExport(String ownerCode, ClaimStatus status, ClaimCategory category,
                                                  LocalDate from, LocalDate to, int maxRows) {
        Map<String, Object> params = new HashMap<>();
        StringBuilder where = new StringBuilder(" where 1 = 1");
        appendFilters(where, params, ownerCode, status, category, "c.submitted_on", from, to);

        Query query = entityManager.createNativeQuery(
                "select c.* from reimbursement_claim c" + where + " order by " + NEWEST_FIRST,
                ReimbursementClaim.class);
        bind(query, params);
        query.setMaxResults(maxRows);

        @SuppressWarnings("unchecked")
        List<ReimbursementClaim> rows = query.getResultList();
        return rows;
    }

    /** Rows of [status label, claim count, total claimed amount]. ownerCode null = every employee. */
    public List<Object[]> statusTotals(String ownerCode, LocalDate from, LocalDate to) {
        Map<String, Object> params = new HashMap<>();
        StringBuilder where = new StringBuilder(" where 1 = 1");
        appendFilters(where, params, ownerCode, null, null, "c.submitted_on", from, to);

        Query query = entityManager.createNativeQuery(
                "select cast(c.status as text), count(*), coalesce(sum(c.total_amount), 0) "
                        + "from reimbursement_claim c" + where + " group by cast(c.status as text)");
        bind(query, params);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = query.getResultList();
        return rows;
    }

    /** Rows of [category label, claim count, total claimed amount], submitted claims only (no Draft/Cancelled). */
    public List<Object[]> categoryTotals(String ownerCode, LocalDate from, LocalDate to) {
        Map<String, Object> params = new HashMap<>();
        StringBuilder where = new StringBuilder(" where cast(c.status as text) not in ('Draft', 'Cancelled')");
        appendFilters(where, params, ownerCode, null, null, "c.submitted_on", from, to);

        Query query = entityManager.createNativeQuery(
                "select cast(c.category as text), count(*), coalesce(sum(c.total_amount), 0) "
                        + "from reimbursement_claim c" + where + " group by cast(c.category as text)");
        bind(query, params);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = query.getResultList();
        return rows;
    }

    /** One row: [approved amount of Approved+Paid claims, approved amount of Paid claims]. */
    public Object[] approvedAndPaidTotals(String ownerCode, LocalDate from, LocalDate to) {
        Map<String, Object> params = new HashMap<>();
        StringBuilder where = new StringBuilder(" where 1 = 1");
        appendFilters(where, params, ownerCode, null, null, "c.submitted_on", from, to);

        Query query = entityManager.createNativeQuery(
                "select coalesce(sum(case when cast(c.status as text) in ('Approved', 'Paid') then l.approved_amount end), 0), "
                        + "coalesce(sum(case when cast(c.status as text) = 'Paid' then l.approved_amount end), 0) "
                        + "from claim_line l join reimbursement_claim c on c.claim_id = l.claim_id" + where);
        bind(query, params);
        return (Object[]) query.getSingleResult();
    }

    // ---------- internals ----------

    /** owner / status / category / date range. Every part is optional. dateColumn is a constant, never user text. */
    private void appendFilters(StringBuilder where, Map<String, Object> params, String ownerCode, ClaimStatus status,
                               ClaimCategory category, String dateColumn, LocalDate from, LocalDate to) {
        if (ownerCode != null) {
            where.append(" and c.emp_id = :owner");
            params.put("owner", ownerCode);
        }
        if (status != null) {
            where.append(" and cast(c.status as text) = :status");
            params.put("status", status.getLabel());
        }
        if (category != null) {
            where.append(" and cast(c.category as text) = :category");
            params.put("category", category.getLabel());
        }
        if (from != null) {
            where.append(" and ").append(dateColumn).append(" >= :fromDate");
            params.put("fromDate", from);
        }
        if (to != null) {
            where.append(" and ").append(dateColumn).append(" <= :toDate");
            params.put("toDate", to);
        }
    }

    private Page<ReimbursementClaim> page(String where, Map<String, Object> params, Pageable pageable, String orderBy) {
        long total = count(where, params);

        Query dataQuery = entityManager.createNativeQuery(
                "select c.* from reimbursement_claim c" + where + " order by " + orderBy,
                ReimbursementClaim.class);
        bind(dataQuery, params);
        dataQuery.setFirstResult((int) pageable.getOffset());
        dataQuery.setMaxResults(pageable.getPageSize());

        @SuppressWarnings("unchecked")
        List<ReimbursementClaim> rows = dataQuery.getResultList();
        return new PageImpl<>(rows, pageable, total);
    }

    private long count(String where, Map<String, Object> params) {
        Query query = entityManager.createNativeQuery("select count(*) from reimbursement_claim c" + where);
        bind(query, params);
        return ((Number) query.getSingleResult()).longValue();
    }

    private String buildApprovalWhere(ApprovalScope scope, ClaimApprovalTab tab, ApprovalSearch search,
                                      Map<String, Object> params) {
        // Drafts belong to the employee only; they are never on the Approvals page.
        StringBuilder sql = new StringBuilder(" where cast(c.status as text) <> 'Draft'");

        // Scope: Admin/HR/Finance see every claim; a reporting manager sees only their team's claims.
        if (!scope.seeAll()) {
            if (scope.teamCodes() == null || scope.teamCodes().isEmpty()) {
                return " where 1 = 0";
            }
            sql.append(" and c.emp_id in (:team)");
            params.put("team", scope.teamCodes());
        }

        switch (tab) {
            case PENDING_FOR_ME -> appendPendingForMe(sql, scope, params);
            case PENDING -> sql.append(" and cast(c.status as text) in ('Pending Manager', 'Pending Finance')");
            case APPROVED -> sql.append(" and cast(c.status as text) in ('Approved', 'Paid')");
            case REJECTED -> sql.append(" and cast(c.status as text) = 'Rejected'");
            default -> { /* ALL: no extra condition */ }
        }

        if (!search.isEmpty()) {
            List<String> anyOf = new ArrayList<>();
            if (search.claimId() != null) {
                anyOf.add("c.claim_id = :searchClaimId");
                params.put("searchClaimId", search.claimId());
            }
            if (search.employeeCodes() != null && !search.employeeCodes().isEmpty()) {
                anyOf.add("c.emp_id in (:searchCodes)");
                params.put("searchCodes", search.employeeCodes());
            }
            if (search.likeText() != null) {
                anyOf.add("lower(cast(c.category as text)) like :searchLike");
                anyOf.add("lower(cast(c.status as text)) like :searchLike");
                anyOf.add("lower(coalesce(c.project, '')) like :searchLike");
                params.put("searchLike", search.likeText());
            }
            sql.append(" and (").append(String.join(" or ", anyOf)).append(")");
        }
        return sql.toString();
    }

    /**
     * Claims whose current stage the viewer is allowed to act on:
     * Pending Manager for the viewer's team, Pending Finance for Finance. Admin acts on both.
     */
    private void appendPendingForMe(StringBuilder sql, ApprovalScope scope, Map<String, Object> params) {
        if (!scope.allowSelfApproval()) {
            sql.append(" and c.emp_id <> :viewerSelf");
            params.put("viewerSelf", scope.viewerCode());
        }
        List<String> myStages = new ArrayList<>();
        if (scope.admin()) {
            myStages.add("cast(c.status as text) in ('Pending Manager', 'Pending Finance')");
        } else {
            if (scope.teamCodes() != null && !scope.teamCodes().isEmpty()) {
                myStages.add("(cast(c.status as text) = 'Pending Manager' and c.emp_id in (:myTeam))");
                params.put("myTeam", scope.teamCodes());
            }
            if (scope.finance()) {
                myStages.add("cast(c.status as text) = 'Pending Finance'");
            }
        }
        if (myStages.isEmpty()) {
            sql.append(" and 1 = 0");
        } else {
            sql.append(" and (").append(String.join(" or ", myStages)).append(")");
        }
    }

    private static void bind(Query query, Map<String, Object> params) {
        params.forEach(query::setParameter);
    }
}