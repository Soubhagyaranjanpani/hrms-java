package com.hrms.task.api;

import com.fasterxml.jackson.core.type.TypeReference;

import com.hrms.common.dto.response.ApiResponse;
import com.hrms.common.utils.ResponseUtils;

import com.hrms.task.application.GetPerformanceListUseCase;
import com.hrms.task.application.GetPerformanceStatsUseCase;
import com.hrms.task.application.GetTopPerformersUseCase;
import com.hrms.task.application.StartReviewUseCase;
import com.hrms.task.dto.PerformanceResponse;
import com.hrms.task.dto.PerformanceStatsResponse;
import com.hrms.task.dto.StartReviewRequest;
import com.hrms.task.dto.TopPerformerResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping("/api/performance")
@RequiredArgsConstructor
public class PerformanceController {

    private final GetPerformanceListUseCase getPerformanceListUseCase;
    private final GetPerformanceStatsUseCase getPerformanceStatsUseCase;
    private final GetTopPerformersUseCase getTopPerformersUseCase;
    private final StartReviewUseCase startReviewUseCase;

    // ──────────────────────────────────────────────────────────
    // GET /api/performance
    // Used by: Performance.jsx — role-scoped review rows
    // ──────────────────────────────────────────────────────────
    @GetMapping
    public ApiResponse<List<PerformanceResponse>> getAll(Principal p) {
        return ResponseUtils.createSuccessResponse(
                getPerformanceListUseCase.execute(p != null ? p.getName() : null),
                new TypeReference<>() {}
        );
    }

    // ──────────────────────────────────────────────────────────
    // GET /api/performance/stats
    // Used by: Performance.jsx — 4 stat cards computed over viewer's scope
    // ──────────────────────────────────────────────────────────
    @GetMapping("/stats")
    public ApiResponse<PerformanceStatsResponse> getStats(Principal p) {
        return ResponseUtils.createSuccessResponse(
                getPerformanceStatsUseCase.execute(p != null ? p.getName() : null),
                new TypeReference<>() {}
        );
    }

    // ──────────────────────────────────────────────────────────
    // GET /api/performance/top
    // Used by: Performance.jsx — Top Performers within viewer's scope
    // ──────────────────────────────────────────────────────────
    @GetMapping("/top")
    public ApiResponse<List<TopPerformerResponse>> getTopPerformers(Principal p) {
        return ResponseUtils.createSuccessResponse(
                getTopPerformersUseCase.execute(p != null ? p.getName() : null),
                new TypeReference<>() {}
        );
    }

    // ──────────────────────────────────────────────────────────
    // POST /api/performance
    // Restricted to Admin/HR/Manager reviewers within scope
    // ──────────────────────────────────────────────────────────
    @PostMapping
    public ApiResponse<PerformanceResponse> startReview(
            @RequestBody StartReviewRequest req,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                startReviewUseCase.execute(req, p != null ? p.getName() : null),
                new TypeReference<>() {}
        );
    }
}
