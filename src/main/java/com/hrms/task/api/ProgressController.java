package com.hrms.task.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.hrms.common.dto.response.ApiResponse;
import com.hrms.common.utils.ResponseUtils;
import com.hrms.task.application.GetEmployeeProgressUseCase;
import com.hrms.task.application.GetTeamProgressUseCase;
import com.hrms.task.application.TaskProgressDashboardService;
import com.hrms.task.dto.EmployeeProgressResponse;
import com.hrms.task.dto.TaskProgressPageResponse;
import com.hrms.task.dto.TaskProgressSummaryDto;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/progress")
@RequiredArgsConstructor
public class ProgressController {

    private final GetEmployeeProgressUseCase getEmployeeProgressUseCase;
    private final GetTeamProgressUseCase getTeamProgressUseCase;
    private final TaskProgressDashboardService progressDashboardService;

    @GetMapping("/summary")
    public ApiResponse<TaskProgressSummaryDto> summary(
            @RequestParam(required = false) Long branchId,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) Long managerId,
            @RequestParam(required = false) Long employeeId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String priority,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDateTo,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dueDateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dueDateTo,
            @RequestParam(required = false) Integer minProgress,
            @RequestParam(required = false) Integer maxProgress,
            @RequestParam(required = false) Boolean overdue,
            @RequestParam(required = false) String reviewStatus,
            @RequestParam(required = false) Boolean includeArchived,
            @RequestParam(required = false) Boolean onlySubtasks,
            @RequestParam(required = false) Boolean onlyMine,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            Principal p) {
        TaskProgressDashboardService.ProgressFilter filter = new TaskProgressDashboardService.ProgressFilter(
                branchId, departmentId, managerId, employeeId, status, priority,
                startDateFrom, startDateTo, dueDateFrom, dueDateTo,
                minProgress, maxProgress, overdue, reviewStatus,
                includeArchived, onlySubtasks, onlyMine, search
        );
        return ResponseUtils.createSuccessResponse(
                progressDashboardService.getSummary(p.getName(), filter, from, to),
                new TypeReference<>() {}
        );
    }

    @GetMapping("/tasks")
    public ApiResponse<TaskProgressPageResponse> pagedTasks(
            @RequestParam(required = false) Long branchId,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) Long managerId,
            @RequestParam(required = false) Long employeeId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String priority,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDateTo,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dueDateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dueDateTo,
            @RequestParam(required = false) Integer minProgress,
            @RequestParam(required = false) Integer maxProgress,
            @RequestParam(required = false) Boolean overdue,
            @RequestParam(required = false) String reviewStatus,
            @RequestParam(required = false) Boolean includeArchived,
            @RequestParam(required = false) Boolean onlySubtasks,
            @RequestParam(required = false) Boolean onlyMine,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String sort,
            Principal p) {
        TaskProgressDashboardService.ProgressFilter filter = new TaskProgressDashboardService.ProgressFilter(
                branchId, departmentId, managerId, employeeId, status, priority,
                startDateFrom, startDateTo, dueDateFrom, dueDateTo,
                minProgress, maxProgress, overdue, reviewStatus,
                includeArchived, onlySubtasks, onlyMine, search
        );
        return ResponseUtils.createSuccessResponse(
                progressDashboardService.getPagedTasks(p.getName(), filter, page, size, sort),
                new TypeReference<>() {}
        );
    }

    // Logged-in user's own graph
    @GetMapping("/me")
    public ApiResponse<EmployeeProgressResponse> me(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                getEmployeeProgressUseCase.execute(p.getName(), null, from, to),
                new TypeReference<>() {}
        );
    }

    // One employee (self, his manager, Admin, HR only)
    @GetMapping("/employees/{employeeId}")
    public ApiResponse<EmployeeProgressResponse> employee(
            @PathVariable Long employeeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                getEmployeeProgressUseCase.execute(p.getName(), employeeId, from, to),
                new TypeReference<>() {}
        );
    }

    // Everybody the viewer may see, optionally one department
    @GetMapping("/team")
    public ApiResponse<List<EmployeeProgressResponse>> team(
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                getTeamProgressUseCase.execute(p.getName(), departmentId, from, to),
                new TypeReference<>() {}
        );
    }
}
