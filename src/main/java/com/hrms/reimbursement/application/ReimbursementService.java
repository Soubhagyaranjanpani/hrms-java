package com.hrms.reimbursement.application;

import com.hrms.reimbursement.application.ClaimExportBuilder.ExportRow;
import com.hrms.reimbursement.application.port.ReimbursementAttachmentStorage;
import com.hrms.reimbursement.application.port.ReimbursementEmployee;
import com.hrms.reimbursement.application.port.ReimbursementEmployeePort;
import com.hrms.reimbursement.domain.ClaimApprovalTab;
import com.hrms.reimbursement.domain.ClaimCategory;
import com.hrms.reimbursement.domain.ClaimLine;
import com.hrms.reimbursement.domain.ClaimLineStatus;
import com.hrms.reimbursement.domain.ClaimPayoutMode;
import com.hrms.reimbursement.domain.ClaimStatus;
import com.hrms.reimbursement.domain.ReimbursementClaim;
import com.hrms.reimbursement.domain.ReimbursementClaimLog;
import com.hrms.reimbursement.dto.*;
import com.hrms.reimbursement.dto.ClaimLineRequest;
import com.hrms.reimbursement.infrastructure.ClaimLineRepository;
import com.hrms.reimbursement.infrastructure.ReimbursementClaimLogRepository;
import com.hrms.reimbursement.infrastructure.ReimbursementClaimQueryDao;
import com.hrms.reimbursement.infrastructure.ReimbursementClaimQueryDao.ApprovalScope;
import com.hrms.reimbursement.infrastructure.ReimbursementClaimQueryDao.ApprovalSearch;
import com.hrms.reimbursement.infrastructure.ReimbursementClaimRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The one service of the reimbursement module. Every API of ReimbursementController is one method here.
 *
 * It owns the module's repositories. Other modules (employee, logged-in user) and the file store are reached
 * only through ports, so the module can later run as its own microservice.
 *
 * Flow: Draft -> Pending Manager -> Pending Finance -> Approved -> Paid.
 * Rejected and Cancelled are end states. A claim of an employee without a reporting manager skips
 * Pending Manager and goes straight to Pending Finance.
 * reimbursement_claim.total_amount is always the sum of the claimed line amounts; what was approved is the
 * sum of claim_line.approved_amount.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReimbursementService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int IN_LIST_CHUNK = 1000;
    private static final Pattern CLAIM_REFERENCE = Pattern.compile("(?i)^\\s*(?:RC-?)?0*(\\d+)\\s*$");
    private static final Set<String> ALLOWED_ATTACHMENT_TYPES = Set.of("pdf", "png", "jpg", "jpeg");
    private static final Set<ClaimStatus> CANCELLABLE =
            EnumSet.of(ClaimStatus.DRAFT, ClaimStatus.PENDING_MANAGER, ClaimStatus.PENDING_FINANCE);
    private static final List<ClaimStatus> SUBMITTED_STATUSES = List.of(ClaimStatus.PENDING_MANAGER,
            ClaimStatus.PENDING_FINANCE, ClaimStatus.APPROVED, ClaimStatus.PAID, ClaimStatus.REJECTED);

    private final ReimbursementClaimRepository claimRepository;
    private final ClaimLineRepository lineRepository;
    private final ReimbursementClaimLogRepository logRepository;
    private final ReimbursementClaimQueryDao queryDao;
    private final ReimbursementEmployeePort employees;
    private final ReimbursementAttachmentStorage attachmentStorage;
    private final ReimbursementAccessGuard guard;
    private final ReimbursementMapper mapper;
    private final ClaimExportBuilder exportBuilder;

    @Value("${hrms.reimbursement.attachment-max-bytes:5242880}")
    private long attachmentMaxBytes = 5_242_880L;

    @Value("${hrms.reimbursement.export-max-rows:10000}")
    private int exportMaxRows = 10_000;

    // =====================================================================================================
    // A. Claim CRUD (employee)
    // =====================================================================================================

    /** GET /claims: the logged-in employee's own claims, newest first. page is 0-based; size is capped at 100. */
    public ClaimPageResponse<ClaimResponse> getClaims(ClaimStatus status, ClaimCategory category,
                                                      LocalDate fromDate, LocalDate toDate, int page, int size) {
        requireValidRange(fromDate, toDate);
        ReimbursementActor me = guard.currentActor();
        Page<ReimbursementClaim> result =
                queryDao.findMine(me.employeeCode(), status, category, fromDate, toDate, pageable(page, size));
        return toPage(result, me);
    }

    /** GET /claims/{claimId}: one claim with its lines and the buttons the logged-in user may use. */
    public ClaimDetailsResponse getClaim(Long claimId) {
        ReimbursementActor me = guard.currentActor();
        ReimbursementClaim claim = findClaim(claimId);
        ReimbursementEmployee claimant = claimantOf(claim, me);
        guard.assertCanView(me, claim, claimant);
        return details(claim, claimant, lineRepository.findByClaimIdOrderByLineIdAsc(claimId), me);
    }

    /** POST /claims: creates a Draft with its lines. Nothing is sent for approval yet. */
    @Transactional
    public ClaimDetailsResponse createClaim(ClaimCreateRequest request) {
        ReimbursementActor me = guard.currentActor();

        ReimbursementClaim claim = new ReimbursementClaim();
        claim.setEmpId(me.employeeCode());
        claim.setStatus(ClaimStatus.DRAFT);
        claim.setSubmittedOn(LocalDate.now());
        claim.setCategory(request.getCategory());
        claim.setProject(blankToNull(request.getProject()));
        claim.setTotalAmount(BigDecimal.ZERO.setScale(2));
        claim.setCreatedBy(me.employeeCode());
        claim = claimRepository.save(claim);

        Set<String> usedBills = new HashSet<>();
        List<ClaimLine> lines = new ArrayList<>();
        for (ClaimLineRequest lineRequest : request.getLines()) {
            ClaimLine line = new ClaimLine();
            line.setClaimId(claim.getClaimId());
            line.setLineStatus(ClaimLineStatus.PENDING);
            applyLine(line, lineRequest, me);
            if (line.getBillFile() != null && !usedBills.add(line.getBillFile())) {
                throw badRequest("The same bill file is used on two lines");
            }
            lines.add(line);
        }
        lines = lineRepository.saveAll(lines);

        recalculateTotal(claim, lines, me);
        log.info("[REIMBURSEMENT] {} created draft claim {} with {} line(s)", me.employeeCode(), claim.getClaimId(), lines.size());
        return details(claim, me.employee(), lines, me);
    }

    /** PUT /claims/{claimId}: change category and project of a Draft. Owner only. */
    @Transactional
    public ClaimDetailsResponse updateClaim(Long claimId, ClaimUpdateRequest request) {
        ReimbursementActor me = guard.currentActor();
        ReimbursementClaim claim = findDraftOfOwner(claimId, me, "edited");

        claim.setCategory(request.getCategory());
        claim.setProject(blankToNull(request.getProject()));
        claim.setModifiedBy(me.employeeCode());
        claim = claimRepository.save(claim);
        return details(claim, me.employee(), lineRepository.findByClaimIdOrderByLineIdAsc(claimId), me);
    }

    /** DELETE /claims/{claimId}: cancels a claim that is not approved yet (Draft, Pending Manager or Pending Finance). */
    @Transactional
    public ClaimResponse cancelClaim(Long claimId) {
        ReimbursementActor me = guard.currentActor();
        ReimbursementClaim claim = findClaimForUpdate(claimId);
        guard.assertOwner(me, claim);
        if (!CANCELLABLE.contains(claim.getStatus())) {
            throw badRequest("A claim that is " + claim.getStatus().getLabel() + " cannot be cancelled");
        }
        move(claim, ClaimStatus.CANCELLED, ReimbursementClaimLog.CANCELLED, me, null);
        return respond(claim, me.employee(), lineRepository.findByClaimIdOrderByLineIdAsc(claimId), me);
    }

    /**
     * POST /claims/{claimId}/submit: Draft -> Pending Manager (or Pending Finance when the employee has no
     * reporting manager). The optional note is kept in the claim's history.
     */
    @Transactional
    public ClaimResponse submitClaim(Long claimId, ClaimActionRequest request) {
        ReimbursementActor me = guard.currentActor();
        ReimbursementClaim claim = findDraftOfOwner(claimId, me, "submitted");

        List<ClaimLine> lines = lineRepository.findByClaimIdOrderByLineIdAsc(claimId);
        if (lines.isEmpty()) {
            throw badRequest("Add at least one expense line before submitting");
        }
        recalculateTotal(claim, lines, me);

        ClaimStatus next = me.employee().managerCode() != null
                ? ClaimStatus.PENDING_MANAGER
                : ClaimStatus.PENDING_FINANCE;
        claim.setSubmittedOn(LocalDate.now());
        move(claim, next, ReimbursementClaimLog.SUBMITTED, me, remarksOf(request));
        return respond(claim, me.employee(), lines, me);
    }

    // =====================================================================================================
    // B. Claim lines
    // =====================================================================================================

    /** GET /claims/{claimId}/lines */
    public List<ClaimLineResponse> getClaimLines(Long claimId) {
        ReimbursementActor me = guard.currentActor();
        ReimbursementClaim claim = findClaim(claimId);
        guard.assertCanView(me, claim, claimantOf(claim, me));
        return lineRepository.findByClaimIdOrderByLineIdAsc(claimId).stream().map(mapper::toLineResponse).toList();
    }

    /** POST /claims/{claimId}/lines: Draft only. Returns the claim so the new total is visible. */
    @Transactional
    public ClaimDetailsResponse addClaimLine(Long claimId, ClaimLineRequest request) {
        ReimbursementActor me = guard.currentActor();
        ReimbursementClaim claim = findDraftOfOwner(claimId, me, "changed");

        ClaimLine line = new ClaimLine();
        line.setClaimId(claimId);
        line.setLineStatus(ClaimLineStatus.PENDING);
        applyLine(line, request, me);
        lineRepository.save(line);

        return afterLineChange(claim, me);
    }

    /** PUT /claims/{claimId}/lines/{lineId}: Draft only. */
    @Transactional
    public ClaimDetailsResponse updateClaimLine(Long claimId, Long lineId, ClaimLineRequest request) {
        ReimbursementActor me = guard.currentActor();
        ReimbursementClaim claim = findDraftOfOwner(claimId, me, "changed");
        ClaimLine line = findLine(lineId, claimId);

        String oldBill = line.getBillFile();
        applyLine(line, request, me);
        lineRepository.save(line);
        if (oldBill != null && !oldBill.equals(line.getBillFile())) {
            attachmentStorage.delete(me.employeeCode(), oldBill);
        }
        return afterLineChange(claim, me);
    }

    /** DELETE /claims/{claimId}/lines/{lineId}: Draft only. Its bill file is deleted too. */
    @Transactional
    public ClaimDetailsResponse deleteClaimLine(Long claimId, Long lineId) {
        ReimbursementActor me = guard.currentActor();
        ReimbursementClaim claim = findDraftOfOwner(claimId, me, "changed");
        ClaimLine line = findLine(lineId, claimId);

        lineRepository.delete(line);
        lineRepository.flush();
        if (line.getBillFile() != null) {
            attachmentStorage.delete(me.employeeCode(), line.getBillFile());
        }
        return afterLineChange(claim, me);
    }

    // =====================================================================================================
    // C. Approval workflow
    // =====================================================================================================

    /**
     * GET /approvals/pending: claims waiting for the logged-in approver (tab PENDING_FOR_ME, the default).
     * The other tabs (ALL, PENDING, APPROVED, REJECTED) give the full Approvals page. Admin, HR and Finance
     * see every submitted claim; a manager sees the claims of their direct reports.
     */
    public ClaimApprovalPageResponse getPendingApprovals(ClaimApprovalTab tab, String search, int page, int size) {
        ReimbursementActor me = guard.currentActor();
        List<String> team = employees.findTeamCodes(me.employeeCode());
        ApprovalScope scope = new ApprovalScope(me.employeeCode(), me.seesAll(), me.admin(), me.finance(),
                guard.allowsSelfApproval(), team);

        Page<ReimbursementClaim> result = queryDao.findForApproval(scope, tab, buildSearch(search), pageable(page, size));

        Map<String, Long> tabCounts = new LinkedHashMap<>();
        for (ClaimApprovalTab t : ClaimApprovalTab.values()) {
            tabCounts.put(t.name(), queryDao.countForApproval(scope, t));
        }
        return ClaimApprovalPageResponse.of(toPage(result, me), tabCounts);
    }

    /**
     * POST /claims/{claimId}/manager-approve: the reporting manager (or Admin) decides at Pending Manager.
     * APPROVE and PARTIAL move the claim to Pending Finance; REJECT ends it.
     */
    @Transactional
    public ClaimDetailsResponse managerApprove(Long claimId, ManagerDecisionRequest request) {
        ReimbursementActor me = guard.currentActor();
        ReimbursementClaim claim = findClaimForUpdate(claimId);
        ReimbursementEmployee claimant = claimantOf(claim, me);
        requireStatus(claim, ClaimStatus.PENDING_MANAGER, "This claim is not waiting for manager approval");
        guard.assertCanAct(me, claim, claimant);

        List<ClaimLine> lines = lineRepository.findByClaimIdOrderByLineIdAsc(claimId);
        String remarks = blankToNull(request.getRemarks());

        switch (request.getDecision()) {
            case REJECT -> {
                if (remarks == null) throw badRequest("Remarks are required when rejecting a claim");
                rejectLines(lines);
                move(claim, ClaimStatus.REJECTED, ReimbursementClaimLog.REJECTED, me, remarks);
            }
            case APPROVE -> {
                approveLinesInFull(lines);
                move(claim, ClaimStatus.PENDING_FINANCE, ReimbursementClaimLog.APPROVED, me, remarks);
            }
            case PARTIAL -> {
                BigDecimal approved = applyPartialDecision(lines, request.getLines());
                String note = "Approved INR " + approved.toPlainString() + " of INR " + claim.getTotalAmount().toPlainString()
                        + (remarks != null ? ". " + remarks : "");
                move(claim, ClaimStatus.PENDING_FINANCE, ReimbursementClaimLog.PARTIALLY_APPROVED, me, note);
            }
        }
        return details(claim, claimant, lines, me);
    }

    /**
     * POST /claims/{claimId}/finance-approve: Finance (or Admin) approves the payout at Pending Finance and
     * chooses how it will be paid. Pending Finance -> Approved. Amounts are not changed here.
     */
    @Transactional
    public ClaimDetailsResponse financeApprove(Long claimId, FinanceApproveRequest request) {
        ReimbursementActor me = guard.currentActor();
        ReimbursementClaim claim = findClaimForUpdate(claimId);
        ReimbursementEmployee claimant = claimantOf(claim, me);
        requireStatus(claim, ClaimStatus.PENDING_FINANCE, "This claim is not waiting for finance approval");
        guard.assertCanAct(me, claim, claimant);

        List<ClaimLine> lines = lineRepository.findByClaimIdOrderByLineIdAsc(claimId);
        if (lines.stream().allMatch(l -> l.getApprovedAmount() == null)) {
            // the manager stage was skipped (employee has no reporting manager): approve in full
            approveLinesInFull(lines);
        }
        claim.setPayoutMode(request.getPayoutMode());

        String remarks = blankToNull(request.getRemarks());
        String note = "Payout mode: " + request.getPayoutMode().getLabel() + (remarks != null ? ". " + remarks : "");
        move(claim, ClaimStatus.APPROVED, ReimbursementClaimLog.APPROVED, me, note);
        return details(claim, claimant, lines, me);
    }

    /** POST /claims/{claimId}/reject: reject at the current stage (Pending Manager or Pending Finance). Reason required. */
    @Transactional
    public ClaimDetailsResponse rejectClaim(Long claimId, ClaimActionRequest request) {
        ReimbursementActor me = guard.currentActor();
        ReimbursementClaim claim = findClaimForUpdate(claimId);
        ReimbursementEmployee claimant = claimantOf(claim, me);
        guard.assertCanAct(me, claim, claimant);

        String reason = remarksOf(request);
        if (reason == null) {
            throw badRequest("Remarks are required when rejecting a claim");
        }
        List<ClaimLine> lines = lineRepository.findByClaimIdOrderByLineIdAsc(claimId);
        rejectLines(lines);
        move(claim, ClaimStatus.REJECTED, ReimbursementClaimLog.REJECTED, me, reason);
        return details(claim, claimant, lines, me);
    }

    /** GET /claims/{claimId}/history: who did what and when, oldest first. */
    public List<ClaimHistoryResponse> getClaimHistory(Long claimId) {
        ReimbursementActor me = guard.currentActor();
        ReimbursementClaim claim = findClaim(claimId);
        guard.assertCanView(me, claim, claimantOf(claim, me));
        return logRepository.findByClaimIdOrderByLogIdAsc(claimId).stream().map(mapper::toHistoryResponse).toList();
    }

    // =====================================================================================================
    // D. Payout
    // =====================================================================================================

    /** POST /claims/{claimId}/payout: Finance (or Admin) records the payment of an Approved claim. Approved -> Paid. */
    @Transactional
    public ClaimDetailsResponse markClaimPaid(Long claimId, ClaimPayoutRequest request) {
        ReimbursementActor me = guard.currentActor();
        ReimbursementClaim claim = findClaimForUpdate(claimId);
        guard.assertCanMarkPaid(me, claim);

        ClaimPayoutMode mode = request.getPayoutMode() != null ? request.getPayoutMode() : claim.getPayoutMode();
        if (mode == null) {
            throw badRequest("payoutMode is required: this claim has no payout mode yet");
        }
        claim.setPayoutMode(mode);
        claim.setPayoutDate(request.getPayoutDate() != null ? request.getPayoutDate() : LocalDate.now());

        List<ClaimLine> lines = lineRepository.findByClaimIdOrderByLineIdAsc(claimId);
        BigDecimal amount = ReimbursementMapper.approvedTotal(lines);
        String remarks = blankToNull(request.getRemarks());
        String note = "Paid INR " + (amount != null ? amount.toPlainString() : claim.getTotalAmount().toPlainString())
                + " by " + mode.getLabel() + (remarks != null ? ". " + remarks : "");
        move(claim, ClaimStatus.PAID, ReimbursementClaimLog.PAID, me, note);
        return details(claim, claimantOf(claim, me), lines, me);
    }

    /**
     * GET /payouts (finance view): Paid claims by default; status APPROVED lists the ones still to be paid.
     * The date range filters payout_date for Paid claims and submitted_on for Approved ones.
     */
    public ClaimPageResponse<ClaimResponse> getPayouts(ClaimStatus status, ClaimPayoutMode mode,
                                                       LocalDate fromDate, LocalDate toDate, int page, int size) {
        ClaimStatus filter = status != null ? status : ClaimStatus.PAID;
        if (filter != ClaimStatus.PAID && filter != ClaimStatus.APPROVED) {
            throw badRequest("status must be PAID or APPROVED");
        }
        requireValidRange(fromDate, toDate);
        ReimbursementActor me = guard.currentActor();
        guard.assertSeesAll(me);
        return toPage(queryDao.findPayouts(filter, mode, fromDate, toDate, pageable(page, size)), me);
    }

    /** GET /payouts/payroll-pending: Approved claims Finance chose to pay through payroll, oldest first. */
    public ClaimPageResponse<ClaimResponse> getPayrollPending(int page, int size) {
        ReimbursementActor me = guard.currentActor();
        guard.assertSeesAll(me);
        return toPage(queryDao.findPayrollPending(pageable(page, size)), me);
    }

    // =====================================================================================================
    // E. Masters
    // =====================================================================================================

    /** GET /categories */
    public List<ClaimCategoryOption> getClaimCategories() {
        return Arrays.stream(ClaimCategory.values())
                .map(c -> new ClaimCategoryOption(c, c.getLabel()))
                .toList();
    }

    // =====================================================================================================
    // F. Attachments (bills)
    // =====================================================================================================

    /** POST /attachments/upload: saves a bill for the logged-in employee. Send the fileId as billFile on a line. */
    public ClaimAttachmentResponse uploadAttachment(String originalFileName, long sizeBytes, InputStream content) {
        if (originalFileName == null || originalFileName.isBlank()) {
            throw badRequest("File name is missing");
        }
        if (sizeBytes <= 0) {
            throw badRequest("The file is empty");
        }
        if (sizeBytes > attachmentMaxBytes) {
            throw badRequest("The file is too large (maximum " + (attachmentMaxBytes / (1024 * 1024)) + " MB)");
        }
        int dot = originalFileName.lastIndexOf('.');
        String extension = dot < 0 ? "" : originalFileName.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (!ALLOWED_ATTACHMENT_TYPES.contains(extension)) {
            throw badRequest("Only PDF, PNG and JPG files are allowed");
        }

        ReimbursementActor me = guard.currentActor();
        try {
            String fileId = attachmentStorage.store(me.employeeCode(), originalFileName, content);
            return new ClaimAttachmentResponse(fileId, ReimbursementMapper.attachmentName(fileId), sizeBytes);
        } catch (IOException e) {
            log.error("[REIMBURSEMENT] Could not store bill {}", originalFileName, e);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not store the bill");
        }
    }

    /**
     * GET /attachments/{fileId}: a bill attached to a claim can be opened by whoever may view that claim;
     * a bill that is not attached yet only by the employee who uploaded it.
     */
    public AttachmentFile downloadAttachment(String fileId) {
        ReimbursementActor me = guard.currentActor();

        String ownerCode = me.employeeCode();
        Optional<ClaimLine> line = lineRepository.findFirstByBillFile(fileId);
        if (line.isPresent()) {
            ReimbursementClaim claim = findClaim(line.get().getClaimId());
            guard.assertCanView(me, claim, claimantOf(claim, me));
            ownerCode = claim.getEmpId();
        }
        Resource resource = attachmentStorage.load(ownerCode, fileId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Bill file not found"));
        return new AttachmentFile(resource, ReimbursementMapper.attachmentName(fileId));
    }

    /**
     * DELETE /attachments/{fileId}: only the employee who uploaded the bill. A bill on a line of a Draft claim is
     * detached from the line first; a bill on a submitted claim cannot be deleted.
     */
    @Transactional
    public void deleteAttachment(String fileId) {
        ReimbursementActor me = guard.currentActor();

        Optional<ClaimLine> found = lineRepository.findFirstByBillFile(fileId);
        if (found.isPresent()) {
            ReimbursementClaim claim = findClaimForUpdate(found.get().getClaimId());
            guard.assertOwner(me, claim);
            requireStatus(claim, ClaimStatus.DRAFT, "A bill on a submitted claim cannot be deleted");
            ClaimLine line = found.get();
            line.setBillFile(null);
            lineRepository.save(line);
        }
        if (!attachmentStorage.delete(me.employeeCode(), fileId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Bill file not found");
        }
    }

    // =====================================================================================================
    // G. Reports
    // =====================================================================================================

    /** GET /reports/summary: dashboard numbers (everyone for Admin/HR/Finance, own claims for the rest). */
    public ClaimDashboardSummaryResponse getDashboardSummary(LocalDate fromDate, LocalDate toDate) {
        requireValidRange(fromDate, toDate);
        ReimbursementActor me = guard.currentActor();
        String owner = me.seesAll() ? null : me.employeeCode();

        Map<ClaimStatus, Long> counts = new EnumMap<>(ClaimStatus.class);
        Map<ClaimStatus, BigDecimal> amounts = new EnumMap<>(ClaimStatus.class);
        for (Object[] row : queryDao.statusTotals(owner, fromDate, toDate)) {
            ClaimStatus status = ClaimStatus.fromLabel((String) row[0]);
            counts.put(status, ((Number) row[1]).longValue());
            amounts.put(status, toMoney(row[2]));
        }

        List<ClaimStatusTotal> byStatus = new ArrayList<>();
        for (ClaimStatus status : ClaimStatus.values()) {
            byStatus.add(new ClaimStatusTotal(status, status.getLabel(),
                    counts.getOrDefault(status, 0L), amounts.getOrDefault(status, zero())));
        }

        List<ClaimCategoryTotal> byCategory = new ArrayList<>();
        for (Object[] row : queryDao.categoryTotals(owner, fromDate, toDate)) {
            ClaimCategory category = ClaimCategory.fromLabel((String) row[0]);
            byCategory.add(new ClaimCategoryTotal(category, category.getLabel(),
                    ((Number) row[1]).longValue(), toMoney(row[2])));
        }
        byCategory.sort(Comparator.comparing(ClaimCategoryTotal::amount).reversed());

        Object[] approvedAndPaid = queryDao.approvedAndPaidTotals(owner, fromDate, toDate);

        ClaimDashboardSummaryResponse summary = new ClaimDashboardSummaryResponse();
        summary.setOrganisationWide(owner == null);
        summary.setFromDate(fromDate);
        summary.setToDate(toDate);
        summary.setByStatus(byStatus);
        summary.setByCategory(byCategory);
        summary.setTotalClaims(SUBMITTED_STATUSES.stream().mapToLong(s -> counts.getOrDefault(s, 0L)).sum());
        summary.setClaimedAmount(sum(amounts, SUBMITTED_STATUSES));
        summary.setApprovedAmount(toMoney(approvedAndPaid[0]));
        summary.setPaidAmount(toMoney(approvedAndPaid[1]));
        List<ClaimStatus> pending = List.of(ClaimStatus.PENDING_MANAGER, ClaimStatus.PENDING_FINANCE);
        summary.setPendingClaims(pending.stream().mapToLong(s -> counts.getOrDefault(s, 0L)).sum());
        summary.setPendingAmount(sum(amounts, pending));
        return summary;
    }

    /**
     * GET /reports/export: claims as CSV or Excel (format csv or xlsx). Admin/HR/Finance export every employee,
     * everybody else only their own claims. At most hrms.reimbursement.export-max-rows rows (default 10000).
     */
    public ClaimExportFile exportClaims(String format, ClaimStatus status, ClaimCategory category,
                                        LocalDate fromDate, LocalDate toDate) {
        String type = format == null ? "csv" : format.trim().toLowerCase(Locale.ROOT);
        if (!type.equals("csv") && !type.equals("xlsx")) {
            throw badRequest("format must be csv or xlsx");
        }
        requireValidRange(fromDate, toDate);
        ReimbursementActor me = guard.currentActor();
        String owner = me.seesAll() ? null : me.employeeCode();

        List<ReimbursementClaim> claims = queryDao.findForExport(owner, status, category, fromDate, toDate, exportMaxRows);
        Map<Long, List<ClaimLine>> linesByClaim = linesByClaim(claims.stream().map(ReimbursementClaim::getClaimId).toList());
        Map<String, ReimbursementEmployee> byCode =
                employees.findByCodes(claims.stream().map(ReimbursementClaim::getEmpId).collect(Collectors.toSet()));

        List<ExportRow> rows = new ArrayList<>();
        for (ReimbursementClaim c : claims) {
            List<ClaimLine> lines = linesByClaim.getOrDefault(c.getClaimId(), List.of());
            ReimbursementEmployee e = byCode.get(c.getEmpId());
            rows.add(new ExportRow(
                    ReimbursementMapper.refNo(c.getClaimId()), c.getEmpId(),
                    e != null ? e.fullName() : null, e != null ? e.department() : null,
                    c.getCategory().getLabel(), c.getProject(), c.getStatus().getLabel(),
                    String.valueOf(c.getSubmittedOn()), lines.size(), c.getTotalAmount(),
                    ReimbursementMapper.approvedTotal(lines),
                    c.getPayoutMode() != null ? c.getPayoutMode().getLabel() : null,
                    c.getPayoutDate() != null ? c.getPayoutDate().toString() : null));
        }

        String fileName = "reimbursement-claims-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "." + type;
        try {
            if (type.equals("csv")) {
                return new ClaimExportFile(fileName, "text/csv; charset=UTF-8", exportBuilder.toCsv(rows));
            }
            return new ClaimExportFile(fileName,
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", exportBuilder.toXlsx(rows));
        } catch (IOException e) {
            log.error("[REIMBURSEMENT] Could not build the {} export", type, e);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not build the export file");
        }
    }

    // =====================================================================================================
    // helpers
    // =====================================================================================================

    /** Changes the status, stamps who did it, saves, and writes the history row. */
    private void move(ReimbursementClaim claim, ClaimStatus next, String action, ReimbursementActor me, String remarks) {
        ClaimStatus previous = claim.getStatus();
        claim.setStatus(next);
        claim.setModifiedBy(me.employeeCode());
        claimRepository.save(claim);

        ReimbursementClaimLog entry = new ReimbursementClaimLog();
        entry.setClaimId(claim.getClaimId());
        entry.setAction(action);
        entry.setFromStatus(previous != null ? previous.getLabel() : null);
        entry.setToStatus(next.getLabel());
        entry.setActedByCode(me.employeeCode());
        entry.setActedByName(me.fullName());
        entry.setRemarks(remarks);
        logRepository.save(entry);

        log.info("[REIMBURSEMENT] claim {}: {} -> {} by {} ({})", claim.getClaimId(),
                previous != null ? previous.getLabel() : null, next.getLabel(), me.employeeCode(), action);
    }

    /** Copies the form into a line and checks the bill file (it must be the owner's upload and not used elsewhere). */
    private void applyLine(ClaimLine line, ClaimLineRequest request, ReimbursementActor me) {
        String billFile = blankToNull(request.getBillFile());
        if (billFile != null) {
            if (!attachmentStorage.exists(me.employeeCode(), billFile)) {
                throw badRequest("Bill file not found: upload it first with POST /attachments/upload");
            }
            Optional<ClaimLine> usedBy = lineRepository.findFirstByBillFile(billFile);
            if (usedBy.isPresent() && !usedBy.get().getLineId().equals(line.getLineId())) {
                throw badRequest("This bill file is already attached to another line");
            }
        }
        line.setExpenseDate(request.getExpenseDate());
        line.setAmount(request.getAmount().setScale(2, RoundingMode.HALF_UP));
        line.setDescription(request.getDescription().trim());
        line.setBillFile(billFile);
    }

    /** After a line was added, changed or removed: refresh the claim's total and return the claim. */
    private ClaimDetailsResponse afterLineChange(ReimbursementClaim claim, ReimbursementActor me) {
        List<ClaimLine> lines = lineRepository.findByClaimIdOrderByLineIdAsc(claim.getClaimId());
        recalculateTotal(claim, lines, me);
        return details(claim, me.employee(), lines, me);
    }

    /** total_amount = sum of the claimed line amounts. */
    private void recalculateTotal(ReimbursementClaim claim, List<ClaimLine> lines, ReimbursementActor me) {
        BigDecimal total = lines.stream().map(ClaimLine::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        claim.setTotalAmount(total.setScale(2, RoundingMode.HALF_UP));
        claim.setModifiedBy(me.employeeCode());
        claimRepository.save(claim);
    }

    private void approveLinesInFull(List<ClaimLine> lines) {
        for (ClaimLine line : lines) {
            line.setApprovedAmount(line.getAmount());
            line.setLineStatus(ClaimLineStatus.APPROVED);
        }
        lineRepository.saveAll(lines);
    }

    private void rejectLines(List<ClaimLine> lines) {
        for (ClaimLine line : lines) {
            line.setApprovedAmount(BigDecimal.ZERO.setScale(2));
            line.setLineStatus(ClaimLineStatus.REJECTED);
        }
        lineRepository.saveAll(lines);
    }

    /** Applies the manager's per-line cuts and returns the approved total. Lines that are not listed are approved in full. */
    private BigDecimal applyPartialDecision(List<ClaimLine> lines, List<ClaimLineDecision> decisions) {
        if (decisions == null || decisions.isEmpty()) {
            throw badRequest("PARTIAL needs 'lines': list the lines you want to cut with their approvedAmount");
        }
        Set<Long> lineIds = lines.stream().map(ClaimLine::getLineId).collect(Collectors.toSet());
        Map<Long, BigDecimal> approvedByLine = new HashMap<>();
        for (ClaimLineDecision decision : decisions) {
            if (!lineIds.contains(decision.getLineId())) {
                throw badRequest("Line " + decision.getLineId() + " does not belong to this claim");
            }
            if (approvedByLine.put(decision.getLineId(), decision.getApprovedAmount()) != null) {
                throw badRequest("Line " + decision.getLineId() + " is listed twice");
            }
        }

        BigDecimal approvedTotal = BigDecimal.ZERO;
        boolean reduced = false;
        for (ClaimLine line : lines) {
            BigDecimal approved = approvedByLine.getOrDefault(line.getLineId(), line.getAmount())
                    .setScale(2, RoundingMode.HALF_UP);
            int compared = approved.compareTo(line.getAmount());
            if (compared > 0) {
                throw badRequest("Approved amount of line " + line.getLineId() + " cannot be more than the claimed "
                        + line.getAmount().toPlainString());
            }
            line.setApprovedAmount(approved);
            if (compared == 0) {
                line.setLineStatus(ClaimLineStatus.APPROVED);
            } else {
                reduced = true;
                line.setLineStatus(approved.signum() == 0 ? ClaimLineStatus.REJECTED : ClaimLineStatus.PARTIALLY_APPROVED);
            }
            approvedTotal = approvedTotal.add(approved);
        }
        if (!reduced) {
            throw badRequest("No line was reduced: use decision APPROVE to approve the claim in full");
        }
        if (approvedTotal.signum() == 0) {
            throw badRequest("Every line is cut to 0: use decision REJECT to reject the claim");
        }
        lineRepository.saveAll(lines);
        return approvedTotal;
    }

    private ClaimResponse respond(ReimbursementClaim claim, ReimbursementEmployee claimant,
                                  List<ClaimLine> lines, ReimbursementActor me) {
        ClaimResponse response = mapper.toResponse(claim, claimant, lines);
        response.setWaitingOnMe(claim.getStatus().isPending() && guard.canActOnCurrentStep(me, claim, claimant));
        return response;
    }

    private ClaimDetailsResponse details(ReimbursementClaim claim, ReimbursementEmployee claimant,
                                         List<ClaimLine> lines, ReimbursementActor me) {
        ClaimDetailsResponse details = new ClaimDetailsResponse();
        mapper.fill(details, claim, claimant, lines);
        details.setLines(lines.stream().map(mapper::toLineResponse).toList());

        if (claim.getStatus() == ClaimStatus.REJECTED) {
            details.setRejectionReason(lastRejectionReason(logRepository.findByClaimIdOrderByLogIdAsc(claim.getClaimId())));
        }

        boolean owner = guard.isOwner(me, claim);
        boolean canAct = guard.canActOnCurrentStep(me, claim, claimant);
        details.setWaitingOnMe(canAct);
        details.setCanAct(canAct);
        details.setCanEdit(owner && claim.getStatus() == ClaimStatus.DRAFT);
        details.setCanCancel(owner && CANCELLABLE.contains(claim.getStatus()));
        details.setCanMarkPaid(guard.canMarkPaid(me, claim));
        details.setActionMessage(actionMessage(claim, canAct, details.isCanMarkPaid()));
        return details;
    }

    private ClaimPageResponse<ClaimResponse> toPage(Page<ReimbursementClaim> page, ReimbursementActor me) {
        List<ReimbursementClaim> claims = page.getContent();

        Map<String, ReimbursementEmployee> byCode =
                employees.findByCodes(claims.stream().map(ReimbursementClaim::getEmpId).collect(Collectors.toSet()));
        Map<Long, List<ClaimLine>> linesByClaim =
                linesByClaim(claims.stream().map(ReimbursementClaim::getClaimId).toList());

        List<Long> rejectedIds = claims.stream()
                .filter(c -> c.getStatus() == ClaimStatus.REJECTED)
                .map(ReimbursementClaim::getClaimId)
                .toList();
        Map<Long, String> reasons = new HashMap<>();
        if (!rejectedIds.isEmpty()) {
            // oldest first, so a later rejection overwrites an earlier one
            logRepository.findByClaimIdInAndActionOrderByLogIdAsc(rejectedIds, ReimbursementClaimLog.REJECTED)
                    .forEach(entry -> reasons.put(entry.getClaimId(), entry.getRemarks()));
        }

        return ClaimPageResponse.of(page.map(claim -> {
            ClaimResponse response = respond(claim, byCode.get(claim.getEmpId()),
                    linesByClaim.getOrDefault(claim.getClaimId(), List.of()), me);
            response.setRejectionReason(reasons.get(claim.getClaimId()));
            return response;
        }));
    }

    /** Lines of many claims, loaded in chunks so the IN list stays small. */
    private Map<Long, List<ClaimLine>> linesByClaim(List<Long> claimIds) {
        Map<Long, List<ClaimLine>> byClaim = new HashMap<>();
        for (int from = 0; from < claimIds.size(); from += IN_LIST_CHUNK) {
            List<Long> chunk = claimIds.subList(from, Math.min(from + IN_LIST_CHUNK, claimIds.size()));
            for (ClaimLine line : lineRepository.findByClaimIdIn(chunk)) {
                byClaim.computeIfAbsent(line.getClaimId(), k -> new ArrayList<>()).add(line);
            }
        }
        return byClaim;
    }

    /** Page index below 0 becomes 0; size is kept between 1 and MAX_PAGE_SIZE. Never sorted by the caller. */
    private static Pageable pageable(int page, int size) {
        return PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE));
    }

    /** "RC-0012", "12" -> claim id 12; any text also matches employee name/code, category, project and status. */
    private ApprovalSearch buildSearch(String search) {
        String text = blankToNull(search);
        if (text == null) return ApprovalSearch.none();

        Long claimId = null;
        Matcher matcher = CLAIM_REFERENCE.matcher(text);
        if (matcher.matches() && matcher.group(1).length() <= 18) {
            claimId = Long.parseLong(matcher.group(1));
        }
        String like = "%" + text.toLowerCase(Locale.ROOT) + "%";
        return new ApprovalSearch(like, claimId, employees.searchEmployeeCodes(text));
    }

    private static String lastRejectionReason(List<ReimbursementClaimLog> logs) {
        String reason = null;
        for (ReimbursementClaimLog entry : logs) {
            if (ReimbursementClaimLog.REJECTED.equals(entry.getAction())) reason = entry.getRemarks();
        }
        return reason;
    }

    private String actionMessage(ReimbursementClaim claim, boolean canAct, boolean canMarkPaid) {
        return switch (claim.getStatus()) {
            case DRAFT -> "Draft: not submitted yet";
            case PENDING_MANAGER, PENDING_FINANCE -> canAct
                    ? "Waiting for your approval"
                    : "Waiting for " + claim.getStatus().approverTitle();
            case APPROVED -> canMarkPaid ? "Approved: ready to be paid" : "Approved: waiting for payout";
            case PAID -> "Paid";
            case REJECTED -> "Rejected";
            case CANCELLED -> "Cancelled";
        };
    }

    private void requireStatus(ReimbursementClaim claim, ClaimStatus expected, String message) {
        if (claim.getStatus() != expected) {
            throw badRequest(message + " (this claim is " + claim.getStatus().getLabel() + ")");
        }
    }

    private static void requireValidRange(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw badRequest("fromDate cannot be after toDate");
        }
    }

    /** The claim, locked, owned by the logged-in employee and still a Draft. action = "edited", "submitted"... */
    private ReimbursementClaim findDraftOfOwner(Long claimId, ReimbursementActor me, String action) {
        ReimbursementClaim claim = findClaimForUpdate(claimId);
        guard.assertOwner(me, claim);
        requireStatus(claim, ClaimStatus.DRAFT, "Only a Draft claim can be " + action);
        return claim;
    }

    private ReimbursementEmployee claimantOf(ReimbursementClaim claim, ReimbursementActor me) {
        return guard.isOwner(me, claim) ? me.employee() : employees.findByCode(claim.getEmpId()).orElse(null);
    }

    private ClaimLine findLine(Long lineId, Long claimId) {
        return lineRepository.findByLineIdAndClaimId(lineId, claimId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Line " + lineId + " not found in claim " + claimId));
    }

    private ReimbursementClaim findClaim(Long claimId) {
        return claimRepository.findById(claimId).orElseThrow(() -> notFound(claimId));
    }

    /** Same as findClaim but locks the row until the transaction ends. */
    private ReimbursementClaim findClaimForUpdate(Long claimId) {
        return claimRepository.findForUpdate(claimId).orElseThrow(() -> notFound(claimId));
    }

    private static ResponseStatusException notFound(Long claimId) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Claim not found: " + claimId);
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static String remarksOf(ClaimActionRequest request) {
        return request == null ? null : blankToNull(request.getRemarks());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static BigDecimal toMoney(Object value) {
        BigDecimal amount = value instanceof BigDecimal b ? b : new BigDecimal(String.valueOf(value));
        return amount.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal zero() {
        return BigDecimal.ZERO.setScale(2);
    }

    private static BigDecimal sum(Map<ClaimStatus, BigDecimal> amounts, List<ClaimStatus> statuses) {
        BigDecimal total = zero();
        for (ClaimStatus status : statuses) {
            total = total.add(amounts.getOrDefault(status, zero()));
        }
        return total;
    }
}