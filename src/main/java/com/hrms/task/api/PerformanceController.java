package com.hrms.task.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.hrms.common.dto.response.ApiResponse;
import com.hrms.common.utils.ResponseUtils;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.task.application.*;
import com.hrms.task.domain.RoleType;
import com.hrms.task.dto.*;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/performance")
@RequiredArgsConstructor
public class PerformanceController {

    private final GetPerformanceListUseCase getPerformanceListUseCase;
    private final GetPerformanceStatsUseCase getPerformanceStatsUseCase;
    private final GetTopPerformersUseCase getTopPerformersUseCase;
    private final StartReviewUseCase startReviewUseCase;
    private final TaskPerformanceService taskPerformanceService;
    private final PerformanceDashboardService performanceDashboardService;
    private final AccessScopeService accessScope;
    private final EmployeeRepository employeeRepo;

    @GetMapping
    public ApiResponse<List<PerformanceResponse>> getAll(Principal p) {
        return ResponseUtils.createSuccessResponse(
                getPerformanceListUseCase.execute(p != null ? p.getName() : null),
                new TypeReference<>() {}
        );
    }

    @GetMapping("/stats")
    public ApiResponse<PerformanceStatsResponse> getStats(Principal p) {
        return ResponseUtils.createSuccessResponse(
                getPerformanceStatsUseCase.execute(p != null ? p.getName() : null),
                new TypeReference<>() {}
        );
    }

    @GetMapping("/top")
    public ApiResponse<List<TopPerformerResponse>> getTopPerformers(Principal p) {
        return ResponseUtils.createSuccessResponse(
                getTopPerformersUseCase.execute(p != null ? p.getName() : null),
                new TypeReference<>() {}
        );
    }

    @PostMapping
    public ApiResponse<PerformanceResponse> startReview(
            @RequestBody StartReviewRequest req,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                startReviewUseCase.execute(req, p != null ? p.getName() : null),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/{id}/finalize")
    public ApiResponse<PerformanceResponse> finalizeReview(@PathVariable Long id, Principal p) {
        return ResponseUtils.createSuccessResponse(
                startReviewUseCase.finalizeReview(id, p != null ? p.getName() : null),
                new TypeReference<>() {}
        );
    }

    /** Live task-integrated performance summaries across all employees visible to the viewer (batched). */
    @GetMapping("/summary")
    public ApiResponse<List<TaskPerformanceSummaryDto>> getLiveTeamPerformance(
            @RequestParam(required = false) Long branchId,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodEnd,
            Principal p) {
        Employee viewer = accessScope.currentUser(p != null ? p.getName() : null);
        List<Employee> employees = accessScope.visibleEmployees(viewer).stream()
                .filter(e -> branchId == null || (e.getBranch() != null && branchId.equals(e.getBranch().getId())))
                .filter(e -> departmentId == null || (e.getDepartment() != null && departmentId.equals(e.getDepartment().getId())))
                .toList();
        List<TaskPerformanceSummaryDto> summaries =
                taskPerformanceService.computeBatchSummaries(employees, periodStart, periodEnd);
        return ResponseUtils.createSuccessResponse(summaries, new TypeReference<>() {});
    }

    /** Authoritative performance dashboard overview (volume-weighted KPIs, trend, top performers, department breakdown). */
    @GetMapping("/dashboard")
    public ApiResponse<PerformanceDashboardDto> getPerformanceDashboard(
            @RequestParam(required = false) Long branchId,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) Long managerId,
            @RequestParam(required = false) Long employeeId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Double minScore,
            @RequestParam(required = false) Double maxScore,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodEnd,
            Principal p) {
        PerformanceDashboardService.PerfFilter filter = new PerformanceDashboardService.PerfFilter(
                branchId, departmentId, managerId, employeeId, status, minScore, maxScore, search);
        return ResponseUtils.createSuccessResponse(
                performanceDashboardService.getDashboard(
                        p != null ? p.getName() : null, filter, periodStart, periodEnd),
                new TypeReference<>() {});
    }

    /** Server-side paginated & sorted employee performance list. */
    @GetMapping("/employees/paged")
    public ApiResponse<PerformancePageResponse<TaskPerformanceSummaryDto>> getEmployeesPaged(
            @RequestParam(required = false) Long branchId,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) Long managerId,
            @RequestParam(required = false) Long employeeId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Double minScore,
            @RequestParam(required = false) Double maxScore,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodEnd,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String sort,
            Principal p) {
        PerformanceDashboardService.PerfFilter filter = new PerformanceDashboardService.PerfFilter(
                branchId, departmentId, managerId, employeeId, status, minScore, maxScore, search);
        return ResponseUtils.createSuccessResponse(
                performanceDashboardService.getEmployeesPaged(
                        p != null ? p.getName() : null, filter, periodStart, periodEnd, page, size, sort),
                new TypeReference<>() {});
    }

    /** Server-side paginated & sorted manager performance list (Admin, HR, or Manager self). */
    @GetMapping("/managers/paged")
    public ApiResponse<PerformancePageResponse<ManagerPerformanceDto>> getManagersPaged(
            @RequestParam(required = false) Long branchId,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) Long managerId,
            @RequestParam(required = false) Double minScore,
            @RequestParam(required = false) Double maxScore,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodEnd,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String sort,
            Principal p) {
        PerformanceDashboardService.PerfFilter filter = new PerformanceDashboardService.PerfFilter(
                branchId, departmentId, managerId, null, null, minScore, maxScore, search);
        return ResponseUtils.createSuccessResponse(
                performanceDashboardService.getManagersPaged(
                        p != null ? p.getName() : null, filter, periodStart, periodEnd, page, size, sort),
                new TypeReference<>() {});
    }

    /** Department-wise performance summary across authorized scope. */
    @GetMapping("/departments")
    public ApiResponse<List<DepartmentPerformanceDto>> getDepartmentPerformance(
            @RequestParam(required = false) Long branchId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodEnd,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                performanceDashboardService.getDepartments(
                        p != null ? p.getName() : null, branchId, periodStart, periodEnd),
                new TypeReference<>() {});
    }

    /** Export authorized performance report as CSV (Admin, HR, Manager, or Employee self). */
    @GetMapping("/export")
    public ResponseEntity<byte[]> exportPerformanceCsv(
            @RequestParam(required = false) Long branchId,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) Long managerId,
            @RequestParam(required = false) Long employeeId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Double minScore,
            @RequestParam(required = false) Double maxScore,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodEnd,
            Principal p) {
        PerformanceDashboardService.PerfFilter filter = new PerformanceDashboardService.PerfFilter(
                branchId, departmentId, managerId, employeeId, status, minScore, maxScore, search);
        String csv = performanceDashboardService.exportCsv(
                p != null ? p.getName() : null, filter, periodStart, periodEnd);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("hrms-performance-report.csv").build().toString())
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }

    /** Logged-in employee's personal task-integrated performance history & monthly trend. */
    @GetMapping("/me")
    public ApiResponse<TaskPerformanceSummaryDto> getMyPerformance(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodEnd,
            Principal p) {
        Employee viewer = accessScope.currentUser(p != null ? p.getName() : null);
        return ResponseUtils.createSuccessResponse(
                taskPerformanceService.computeSummary(viewer, periodStart, periodEnd),
                new TypeReference<>() {}
        );
    }

    /** Specific employee's task-integrated performance summary (self, direct manager, Admin, or HR). */
    @GetMapping("/employee/{employeeId}")
    public ApiResponse<TaskPerformanceSummaryDto> getEmployeePerformance(
            @PathVariable Long employeeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodStart,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate periodEnd,
            Principal p) {
        Employee viewer = accessScope.currentUser(p != null ? p.getName() : null);
        Employee target = employeeRepo.findById(employeeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found"));
        accessScope.assertCanViewEmployee(viewer, target);
        return ResponseUtils.createSuccessResponse(
                taskPerformanceService.computeSummary(target, periodStart, periodEnd),
                new TypeReference<>() {}
        );
    }

    /** Returns the active official scoring policy or proposed draft policy (never auto-activated). */
    @GetMapping("/policy")
    public ApiResponse<PerformancePolicyDto> getScoringPolicy(Principal p) {
        accessScope.currentUser(p != null ? p.getName() : null);
        return ResponseUtils.createSuccessResponse(
                taskPerformanceService.getCurrentPolicy(),
                new TypeReference<>() {}
        );
    }

    /** Admin-only update of scoring policy weights; official activation requires explicit confirmation. */
    @PutMapping("/policy")
    public ApiResponse<PerformancePolicyDto> updateScoringPolicy(
            @RequestBody PerformancePolicyDto req,
            @RequestParam(defaultValue = "false") boolean activateOfficial,
            Principal p) {
        Employee actor = accessScope.currentUser(p != null ? p.getName() : null);
        if (accessScope.roleOf(actor) != RoleType.ADMIN) {
            throw accessScope.forbidden("Only Admin can configure performance scoring policies");
        }
        return ResponseUtils.createSuccessResponse(
                taskPerformanceService.saveOrUpdatePolicy(req, actor, activateOfficial),
                new TypeReference<>() {}
        );
    }
}
