package com.hrms.leave.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.hrms.common.dto.response.ApiResponse;
import com.hrms.common.utils.ResponseUtils;
import com.hrms.leave.application.*;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.dto.*;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/leaves")
@RequiredArgsConstructor
public class LeaveController {

    private final ApplyLeaveUseCase applyLeaveUseCase;
    private final ApproveLeaveUseCase approveLeaveUseCase;
    private final RejectLeaveUseCase rejectLeaveUseCase;
    private final GetTeamLeavesUseCase getTeamLeavesUseCase;
    private final GetMyLeavesUseCase getMyLeavesUseCase;
    private final GetLeaveCalendarUseCase getLeaveCalendarUseCase;
    private final GetAllLeavesUseCase getAllLeavesUseCase;
    private final GetLeaveDashboardUseCase getLeaveDashboardUseCase;
    private final GetMyLeaveBalancesUseCase getMyLeaveBalancesUseCase;
    private final ExportMyLeavesCsvUseCase exportMyLeavesCsvUseCase;
    private final GetLeaveTaskOverlapsUseCase getLeaveTaskOverlapsUseCase;
    private final PreviewLeaveUseCase previewLeaveUseCase;
    private final GetLeaveAvailabilityUseCase getLeaveAvailabilityUseCase;

    // 🔥 PREVIEW LEAVE CALCULATION & POLICY VALIDATION
    @Operation(summary = "Preview leave chargeable days, balance, and policy validation")
    @PostMapping("/preview")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<LeavePreviewResponse> previewLeave(
            @RequestBody(required = false) LeavePreviewRequest request,
            Principal principal) {

        return ResponseUtils.createSuccessResponse(
                previewLeaveUseCase.execute(request, principal),
                new TypeReference<>() {}
        );
    }

    // 🔥 MANAGER-SCOPED LEAVE AVAILABILITY FOR TASK SCHEDULING
    @Operation(summary = "Get approved leave availability for team scheduling")
    @GetMapping("/availability")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<List<LeaveAvailabilityResponse>> getLeaveAvailability(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long employeeId,
            Principal principal) {

        return ResponseUtils.createSuccessResponse(
                getLeaveAvailabilityUseCase.execute(startDate, endDate, employeeId, principal),
                new TypeReference<>() {}
        );
    }

    // 🔥 APPLY LEAVE
    @Operation(summary = "Apply for leave")
    @PostMapping("/apply")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<String> applyLeave(
            @RequestBody LeaveApplyRequest request,
            Principal principal) {

        String result = applyLeaveUseCase.execute(request, principal);

        return ResponseUtils.createSuccessResponse(
                result,
                new TypeReference<>() {}
        );
    }

    // 🔥 APPROVE LEAVE
    @Operation(summary = "Approve leave")
    @PostMapping("/approve")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<String> approve(
            @RequestBody LeaveApprovalRequest request,
            Principal principal) {

        String result = approveLeaveUseCase.execute(request, principal);

        return ResponseUtils.createSuccessResponse(
                result,
                new TypeReference<>() {}
        );
    }

    // 🔥 REJECT LEAVE
    @Operation(summary = "Reject leave")
    @PostMapping("/reject")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<String> reject(
            @RequestBody LeaveApprovalRequest request,
            Principal principal) {

        String result = rejectLeaveUseCase.execute(request, principal != null ? principal.getName() : null);

        return ResponseUtils.createSuccessResponse(
                result,
                new TypeReference<>() {}
        );
    }

    // 🔥 MY LEAVES
    @Operation(summary = "Get my leaves")
    @GetMapping("/my")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<List<LeaveResponse>> getMyLeaves(Principal principal) {

        List<LeaveResponse> data = getMyLeavesUseCase.execute(principal);

        return ResponseUtils.createSuccessResponse(
                data,
                new TypeReference<>() {}
        );
    }

    // 🔥 EXPORT MY LEAVE HISTORY (CSV)
    @Operation(summary = "Export authenticated employee leave history as CSV")
    @GetMapping(value = "/my/export", produces = "text/csv")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<byte[]> exportMyLeaves(Principal principal) {
        String csv = exportMyLeavesCsvUseCase.exportCsv(principal);
        String filename = "my-leave-history-" + LocalDate.now() + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }

    // 🔥 MY BALANCES & PROFILE METADATA
    @Operation(summary = "Get logged-in employee leave balances and reporting manager metadata")
    @GetMapping("/my/balances")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<EmployeeLeaveBalanceSummaryResponse> getMyBalances(
            Principal principal,
            @RequestParam(required = false) Integer year) {
        return ResponseUtils.createSuccessResponse(
                getMyLeaveBalancesUseCase.executeMyBalances(principal, year),
                new TypeReference<>() {}
        );
    }

    // 🔥 EMPLOYEE BALANCE BY ID (SCOPED)
    @Operation(summary = "Get authorized employee leave balances by employee ID")
    @GetMapping("/balance/{employeeId}")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<EmployeeLeaveBalanceSummaryResponse> getEmployeeBalance(
            @PathVariable Long employeeId,
            @RequestParam(required = false) Integer year,
            Principal principal) {
        return ResponseUtils.createSuccessResponse(
                getMyLeaveBalancesUseCase.executeForEmployee(employeeId, principal, year),
                new TypeReference<>() {}
        );
    }

    // 🔥 APPLICABLE ACTIVE LEAVE POLICIES (FOR APPLY FORM)
    @Operation(summary = "Get active leave types with their active policy rules")
    @GetMapping("/applicable-policies")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<List<ApplicableLeavePolicyResponse>> getApplicablePolicies() {
        return ResponseUtils.createSuccessResponse(
                getMyLeaveBalancesUseCase.getApplicablePolicies(),
                new TypeReference<>() {}
        );
    }

    // 🔥 TEAM LEAVES
    @Operation(summary = "Get team leaves")
    @GetMapping("/team")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<List<LeaveResponse>> getTeamLeaves(
            Principal principal,
            @RequestParam(required = false) LeaveStatus status) {

        List<LeaveResponse> data = getTeamLeavesUseCase.execute(principal, status);

        return ResponseUtils.createSuccessResponse(
                data,
                new TypeReference<>() {}
        );
    }

    // 🔥 PENDING APPROVALS ASSIGNED TO CURRENT REVIEWER
    @Operation(summary = "Get pending leave approvals assigned to the authenticated reviewer")
    @GetMapping("/pending-approvals")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<List<LeaveResponse>> getPendingApprovals(Principal principal) {
        return ResponseUtils.createSuccessResponse(
                getAllLeavesUseCase.findPendingApprovalsForUser(principal),
                new TypeReference<>() {}
        );
    }

    // 🔥 PENDING LEAVES WITH MISSING APPROVER (EXPLICIT REPORTING)
    @Operation(summary = "Report pending leave requests missing an assigned approver within scope")
    @GetMapping("/missing-approver")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<List<LeaveResponse>> getMissingApproverLeaves(Principal principal) {
        return ResponseUtils.createSuccessResponse(
                getAllLeavesUseCase.findPendingWithMissingApprover(principal),
                new TypeReference<>() {}
        );
    }

    // 🔥 TEAM TASK & APPROVED LEAVE OVERLAPS
    @Operation(summary = "Get active assigned tasks overlapping approved employee leaves")
    @GetMapping("/team/task-overlaps")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<List<LeaveTaskOverlapResponse>> getTeamTaskOverlaps(Principal principal) {
        return ResponseUtils.createSuccessResponse(
                getLeaveTaskOverlapsUseCase.execute(principal),
                new TypeReference<>() {}
        );
    }

    // 🔥 LEAVE CALENDAR (AGGREGATED)
    @Operation(summary = "Get leave calendar")
    @GetMapping("/calendar")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<List<LeaveCalendarResponse>> getCalendar(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            Principal principal) {

        List<LeaveCalendarResponse> data =
                getLeaveCalendarUseCase.execute(startDate, endDate, principal);

        return ResponseUtils.createSuccessResponse(
                data,
                new TypeReference<>() {}
        );
    }

    // 🔥 LEAVE CALENDAR EVENTS (ROLE-SCOPED)
    @Operation(summary = "Get role-scoped leave events for calendar view")
    @GetMapping("/calendar/events")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<List<LeaveResponse>> getCalendarEvents(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            Principal principal) {

        return ResponseUtils.createSuccessResponse(
                getLeaveCalendarUseCase.executeEvents(startDate, endDate, principal),
                new TypeReference<>() {}
        );
    }

    // 🔥 ALL LEAVES (SCOPED FOR HR / ADMIN)
    @Operation(summary = "Get scoped leaves for HR and Admin")
    @GetMapping("/all")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<List<LeaveResponse>> getAllLeaves(
            Principal principal,
            @RequestParam(required = false) LeaveStatus status,
            @RequestParam(required = false) Long branchId,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) Long leaveTypeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size) {
        int pageIndex = Math.max(page - 1, 0);

        return getAllLeavesUseCase.executeScoped(
                principal, status, branchId, departmentId, leaveTypeId, startDate, endDate, search, pageIndex, size);
    }

    // 🔥 LEAVE OVERVIEW (WITH PAGINATION TOTALS & FULL-DATASET SUMMARY)
    @Operation(summary = "Get paginated leave overview with summary counts for HR and Admin")
    @GetMapping("/overview")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<LeaveOverviewResponse> getOverview(
            Principal principal,
            @RequestParam(required = false) LeaveStatus status,
            @RequestParam(required = false) Long branchId,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) Long leaveTypeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size) {
        int pageIndex = Math.max(page - 1, 0);

        return ResponseUtils.createSuccessResponse(
                getAllLeavesUseCase.executeOverview(
                        principal, status, branchId, departmentId, leaveTypeId, startDate, endDate, search, pageIndex, size),
                new TypeReference<>() {}
        );
    }

    @GetMapping("/dashboard")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<LeaveDashboardResponse> getDashboard(
            Principal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {

        return ResponseUtils.createSuccessResponse(
                getLeaveDashboardUseCase.execute(principal, page, size),
                new TypeReference<>() {}
        );
    }
}
