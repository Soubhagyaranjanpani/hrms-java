package com.hrms.reimbursement.api;

import com.hrms.common.dto.response.ApiResponse;
import com.hrms.common.utils.ResponseUtils;
import com.hrms.reimbursement.application.ReimbursementService;
import com.hrms.reimbursement.domain.ClaimApprovalTab;
import com.hrms.reimbursement.domain.ClaimCategory;
import com.hrms.reimbursement.domain.ClaimPayoutMode;
import com.hrms.reimbursement.domain.ClaimStatus;
import com.hrms.reimbursement.dto.*;
import com.hrms.reimbursement.dto.ClaimLineRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Thin HTTP layer: every endpoint is one call to ReimbursementService.
 * Base path /api/reimbursement. Dates are yyyy-MM-dd; page is 0-based and size is capped at 100.
 */
@RestController
@RequestMapping("/api/reimbursement")
@RequiredArgsConstructor
public class ReimbursementController {

    private final ReimbursementService reimbursementService;

    // ---------- A. Claim CRUD (employee) ----------

    /** 1. The logged-in employee's own claims, newest first. */
    @GetMapping("/claims")
    public ResponseEntity<ApiResponse<ClaimPageResponse<ClaimResponse>>> getClaims(
            @RequestParam(required = false) ClaimStatus status,
            @RequestParam(required = false) ClaimCategory category,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ok(reimbursementService.getClaims(status, category, fromDate, toDate, page, size));
    }

    /** 2. One claim with its lines and the buttons the logged-in user may use. */
    @GetMapping("/claims/{claimId}")
    public ResponseEntity<ApiResponse<ClaimDetailsResponse>> getClaim(@PathVariable Long claimId) {
        return ok(reimbursementService.getClaim(claimId));
    }

    /** 3. Create a Draft claim with its lines. */
    @PostMapping("/claims")
    public ResponseEntity<ApiResponse<ClaimDetailsResponse>> createClaim(@Valid @RequestBody ClaimCreateRequest request) {
        return ok(reimbursementService.createClaim(request));
    }

    /** 4. Change category and project of a Draft. */
    @PutMapping("/claims/{claimId}")
    public ResponseEntity<ApiResponse<ClaimDetailsResponse>> updateClaim(
            @PathVariable Long claimId, @Valid @RequestBody ClaimUpdateRequest request) {
        return ok(reimbursementService.updateClaim(claimId, request));
    }

    /** 5. Cancel a claim that is not approved yet (a Draft is cancelled the same way). */
    @DeleteMapping("/claims/{claimId}")
    public ResponseEntity<ApiResponse<ClaimResponse>> cancelClaim(@PathVariable Long claimId) {
        return ok(reimbursementService.cancelClaim(claimId));
    }

    /** 6. Submit a Draft for approval. The optional remarks describe the expense. */
    @PostMapping("/claims/{claimId}/submit")
    public ResponseEntity<ApiResponse<ClaimResponse>> submitClaim(
            @PathVariable Long claimId,
            @Valid @RequestBody(required = false) ClaimActionRequest request) {
        return ok(reimbursementService.submitClaim(claimId, request));
    }

    // ---------- B. Claim lines ----------

    /** 7. */
    @GetMapping("/claims/{claimId}/lines")
    public ResponseEntity<ApiResponse<List<ClaimLineResponse>>> getClaimLines(@PathVariable Long claimId) {
        return ok(reimbursementService.getClaimLines(claimId));
    }

    /** 8. Add a line to a Draft. Returns the claim with its new total. */
    @PostMapping("/claims/{claimId}/lines")
    public ResponseEntity<ApiResponse<ClaimDetailsResponse>> addClaimLine(
            @PathVariable Long claimId, @Valid @RequestBody ClaimLineRequest request) {
        return ok(reimbursementService.addClaimLine(claimId, request));
    }

    /** 9. Change a line of a Draft. Returns the claim with its new total. */
    @PutMapping("/claims/{claimId}/lines/{lineId}")
    public ResponseEntity<ApiResponse<ClaimDetailsResponse>> updateClaimLine(
            @PathVariable Long claimId, @PathVariable Long lineId, @Valid @RequestBody ClaimLineRequest request) {
        return ok(reimbursementService.updateClaimLine(claimId, lineId, request));
    }

    /** 10. Remove a line of a Draft. Returns the claim with its new total. */
    @DeleteMapping("/claims/{claimId}/lines/{lineId}")
    public ResponseEntity<ApiResponse<ClaimDetailsResponse>> deleteClaimLine(
            @PathVariable Long claimId, @PathVariable Long lineId) {
        return ok(reimbursementService.deleteClaimLine(claimId, lineId));
    }

    // ---------- C. Approval workflow ----------

    /**
     * 11. Claims waiting for the logged-in approver (tab PENDING_FOR_ME, the default).
     * Other tabs: ALL, PENDING, APPROVED, REJECTED. search = claim ref (RC-12), employee name/code, category, project.
     */
    @GetMapping("/approvals/pending")
    public ResponseEntity<ApiResponse<ClaimApprovalPageResponse>> getPendingApprovals(
            @RequestParam(defaultValue = "PENDING_FOR_ME") ClaimApprovalTab tab,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ok(reimbursementService.getPendingApprovals(tab, search, page, size));
    }

    /** 12. Reporting manager: APPROVE, PARTIAL (per-line approved amounts) or REJECT. */
    @PostMapping("/claims/{claimId}/manager-approve")
    public ResponseEntity<ApiResponse<ClaimDetailsResponse>> managerApprove(
            @PathVariable Long claimId, @Valid @RequestBody ManagerDecisionRequest request) {
        return ok(reimbursementService.managerApprove(claimId, request));
    }

    /** 13. Finance approves the payout and chooses PAYROLL or BANK_TRANSFER. */
    @PostMapping("/claims/{claimId}/finance-approve")
    public ResponseEntity<ApiResponse<ClaimDetailsResponse>> financeApprove(
            @PathVariable Long claimId, @Valid @RequestBody FinanceApproveRequest request) {
        return ok(reimbursementService.financeApprove(claimId, request));
    }

    /** 14. Reject at the current stage. Remarks (the reason) are required. */
    @PostMapping("/claims/{claimId}/reject")
    public ResponseEntity<ApiResponse<ClaimDetailsResponse>> rejectClaim(
            @PathVariable Long claimId,
            @Valid @RequestBody(required = false) ClaimActionRequest request) {
        return ok(reimbursementService.rejectClaim(claimId, request));
    }

    /** 15. Approval timeline. */
    @GetMapping("/claims/{claimId}/history")
    public ResponseEntity<ApiResponse<List<ClaimHistoryResponse>>> getClaimHistory(@PathVariable Long claimId) {
        return ok(reimbursementService.getClaimHistory(claimId));
    }

    // ---------- D. Payout ----------

    /** 16. Record the payment of an Approved claim (Finance or Admin). */
    @PostMapping("/claims/{claimId}/payout")
    public ResponseEntity<ApiResponse<ClaimDetailsResponse>> markClaimPaid(
            @PathVariable Long claimId,
            @Valid @RequestBody(required = false) ClaimPayoutRequest request) {
        return ok(reimbursementService.markClaimPaid(claimId, request != null ? request : new ClaimPayoutRequest()));
    }

    /** 17. Payout list (HR, Finance, Admin). status PAID (default) or APPROVED. */
    @GetMapping("/payouts")
    public ResponseEntity<ApiResponse<ClaimPageResponse<ClaimResponse>>> getPayouts(
            @RequestParam(required = false) ClaimStatus status,
            @RequestParam(required = false) ClaimPayoutMode mode,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ok(reimbursementService.getPayouts(status, mode, fromDate, toDate, page, size));
    }

    /** 18. Approved claims to include in the next payroll run (HR, Finance, Admin). */
    @GetMapping("/payouts/payroll-pending")
    public ResponseEntity<ApiResponse<ClaimPageResponse<ClaimResponse>>> getPayrollPending(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ok(reimbursementService.getPayrollPending(page, size));
    }

    // ---------- E. Masters ----------

    /** 19. "Category" dropdown. */
    @GetMapping("/categories")
    public ResponseEntity<ApiResponse<List<ClaimCategoryOption>>> getClaimCategories() {
        return ok(reimbursementService.getClaimCategories());
    }

    // 20 (policy-limits) and 21 (projects) are not built yet.

    // ---------- F. Attachments ----------

    /** 22. Upload a bill. Form field name: file (PDF, PNG or JPG). Send the returned fileId as billFile on a line. */
    @PostMapping(value = "/attachments/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<ClaimAttachmentResponse>> uploadAttachment(
            @RequestParam("file") MultipartFile file) throws IOException {
        try (InputStream content = file.getInputStream()) {
            return ok(reimbursementService.uploadAttachment(file.getOriginalFilename(), file.getSize(), content));
        }
    }

    /** 23. Open a bill (inline, so a browser can preview it). */
    @GetMapping("/attachments/{fileId}")
    public ResponseEntity<Resource> downloadAttachment(@PathVariable String fileId) {
        AttachmentFile file = reimbursementService.downloadAttachment(fileId);
        MediaType mediaType = MediaTypeFactory.getMediaType(file.fileName()).orElse(MediaType.APPLICATION_OCTET_STREAM);
        return ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline().filename(file.fileName()).build().toString())
                .body(file.resource());
    }

    /** 24. Delete a bill (the uploader only; not allowed once the claim is submitted). */
    @DeleteMapping("/attachments/{fileId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> deleteAttachment(@PathVariable String fileId) {
        reimbursementService.deleteAttachment(fileId);
        return ok(Map.of("fileId", fileId, "deleted", true));
    }

    // ---------- G. Reports ----------

    /** 25. Dashboard numbers. Optional date range on the submitted date. */
    @GetMapping("/reports/summary")
    public ResponseEntity<ApiResponse<ClaimDashboardSummaryResponse>> getDashboardSummary(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate) {
        return ok(reimbursementService.getDashboardSummary(fromDate, toDate));
    }

    /** 26. Download claims as csv (default) or xlsx. */
    @GetMapping("/reports/export")
    public ResponseEntity<byte[]> exportClaims(
            @RequestParam(defaultValue = "csv") String format,
            @RequestParam(required = false) ClaimStatus status,
            @RequestParam(required = false) ClaimCategory category,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate) {
        ClaimExportFile file = reimbursementService.exportClaims(format, status, category, fromDate, toDate);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(file.fileName()).build().toString())
                .body(file.content());
    }

    private static <T> ResponseEntity<ApiResponse<T>> ok(T data) {
        return ResponseEntity.ok(ResponseUtils.createSuccessResponse(data, null));
    }
}