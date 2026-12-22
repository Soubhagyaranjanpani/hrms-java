package com.hrms.task.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.hrms.common.dto.response.ApiResponse;
import com.hrms.common.utils.ResponseUtils;
import com.hrms.task.application.*;
import com.hrms.task.dto.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/tasks")
@RequiredArgsConstructor
@Tag(name = "Tasks", description = "ClickUp-style task workspace, bulk assignment, workflow, daily reports, dashboard & reporting")
public class TaskController {

    private final CreateTaskUseCase createTaskUseCase;
    private final GetAllTasksUseCase getAllTasksUseCase;
    private final GetMyTasksUseCase getMyTasksUseCase;
    private final GetTaskByIdUseCase getTaskByIdUseCase;
    private final UpdateTaskStatusUseCase updateTaskStatusUseCase;
    private final AddTaskCommentUseCase addTaskCommentUseCase;
    private final SendChangeRequestUseCase sendChangeRequestUseCase;
    private final ApproveChangeRequestUseCase approveChangeRequestUseCase;
    private final RejectChangeRequestUseCase rejectChangeRequestUseCase;
    private final UpdateTaskUseCase updateTaskUseCase;
    private final DeleteTaskUseCase deleteTaskUseCase;
    private final BulkCreateTasksUseCase bulkCreateTasksUseCase;
    private final BulkAssignTasksUseCase bulkAssignTasksUseCase;
    private final GetEmployeeTaskStatsUseCase getEmployeeTaskStatsUseCase;
    private final GetAssignableEmployeesUseCase getAssignableEmployeesUseCase;
    private final TaskDashboardService taskDashboardService;
    private final TaskDailyReportService taskDailyReportService;
    private final TaskWorkspaceFeaturesService workspaceFeaturesService;
    private final AddTaskDependencyUseCase addTaskDependencyUseCase;
    private final TaskCalendarPolicyService calendarPolicyService;
    private final AccessScopeService accessScopeService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private TaskDeadlineCalculationService deadlineCalculationService;

    // ──────────────────────────────────────────────────────────────
    // TASK LIST, SEARCH, FILTER & SERVER-SIDE PAGINATION
    // ──────────────────────────────────────────────────────────────

    @Operation(summary = "Get role-scoped tasks (supports filters; pass page/size to use /paged)")
    @GetMapping
    public ApiResponse<List<TaskResponse>> getAllTasks(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String priority,
            @RequestParam(required = false) Long assigneeId,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) Boolean includeClosed,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                getAllTasksUseCase.execute(p.getName(), status, priority, assigneeId, search, includeClosed),
                new TypeReference<>() {}
        );
    }

    @Operation(summary = "Server-side paginated, filtered & sorted task list")
    @GetMapping("/paged")
    public ApiResponse<TaskPageResponse> getPagedTasks(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String priority,
            @RequestParam(required = false) Long assigneeId,
            @RequestParam(required = false) Long assignedById,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) Long branchId,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) Boolean includeClosed,
            @RequestParam(required = false) Boolean overdue,
            @RequestParam(required = false) Boolean dueToday,
            @RequestParam(required = false) Boolean dueThisWeek,
            @RequestParam(required = false) Boolean unassigned,
            @RequestParam(required = false) Boolean hasSubtasks,
            @RequestParam(required = false) Boolean onlySubtasks,
            @RequestParam(required = false) Boolean includeDeleted,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dueDateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dueDateTo,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String sort,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                getAllTasksUseCase.executePaginated(
                        p.getName(), status, priority, assigneeId, assignedById, departmentId, branchId,
                        search, includeClosed, overdue, dueToday, dueThisWeek, unassigned,
                        hasSubtasks, onlySubtasks, includeDeleted, dueDateFrom, dueDateTo,
                        page, size, sort),
                new TypeReference<>() {}
        );
    }

    @GetMapping("/assignees")
    public ApiResponse<List<DepartmentAssigneesResponse>> assignees(
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) Long parentTaskId,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                getAssignableEmployeesUseCase.execute(p.getName(), departmentId, parentTaskId),
                new TypeReference<>() {}
        );
    }

    @GetMapping("/my")
    public ApiResponse<List<TaskResponse>> myTasks(Principal p) {
        return ResponseUtils.createSuccessResponse(
                getMyTasksUseCase.execute(p.getName()),
                new TypeReference<>() {}
        );
    }

    @GetMapping("/{id}")
    public ApiResponse<TaskResponse> getTask(@PathVariable Long id, Principal p) {
        return ResponseUtils.createSuccessResponse(
                getTaskByIdUseCase.execute(id, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping
    public ApiResponse<TaskResponse> create(@Valid @RequestBody TaskCreateRequest req, Principal p) {
        return ResponseUtils.createSuccessResponse(
                createTaskUseCase.execute(req, p.getName()),
                new TypeReference<>() {}
        );
    }

    @RequestMapping(value = "/{id}", method = {RequestMethod.PUT, RequestMethod.PATCH})
    public ApiResponse<TaskResponse> updateTask(
            @PathVariable Long id,
            @Valid @RequestBody UpdateTaskRequest req,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                updateTaskUseCase.execute(id, req, p.getName()),
                new TypeReference<>() {}
        );
    }

    @DeleteMapping("/{id}")
    public ApiResponse<String> deleteTask(
            @PathVariable Long id,
            @RequestParam(defaultValue = "false") boolean permanent,
            Principal p) {
        if (permanent) {
            BulkDeleteResultResponse res = deleteTaskUseCase.executePermanent(id, p.getName());
            return ResponseUtils.createSuccessResponse(res.getMessage(), new TypeReference<>() {});
        }
        return ResponseUtils.createSuccessResponse(
                deleteTaskUseCase.execute(id, p.getName()),
                new TypeReference<>() {}
        );
    }

    @DeleteMapping("/{id}/permanent")
    public ApiResponse<BulkDeleteResultResponse> permanentlyDeleteTask(@PathVariable Long id, Principal p) {
        return ResponseUtils.createSuccessResponse(
                deleteTaskUseCase.executePermanent(id, p.getName()),
                new TypeReference<>() {}
        );
    }

    // ──────────────────────────────────────────────────────────────
    // BULK OPERATIONS, RESTORE & DUPLICATE
    // ──────────────────────────────────────────────────────────────

    @PostMapping("/bulk")
    public ApiResponse<BulkTaskResponse> createBulk(@Valid @RequestBody BulkTaskCreateRequest req, Principal p) {
        return ResponseUtils.createSuccessResponse(
                bulkCreateTasksUseCase.execute(req, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/bulk-assign")
    public ApiResponse<BulkTaskResponse> assignBulk(@Valid @RequestBody BulkTaskAssignRequest req, Principal p) {
        return ResponseUtils.createSuccessResponse(
                bulkAssignTasksUseCase.execute(req, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/bulk-update")
    public ApiResponse<List<TaskResponse>> updateBulk(@Valid @RequestBody BulkTaskUpdateRequest req, Principal p) {
        return ResponseUtils.createSuccessResponse(
                updateTaskUseCase.executeBulkUpdate(req, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/bulk-delete")
    public ApiResponse<String> deleteBulk(@RequestBody BulkTaskDeleteRequest req, Principal p) {
        if (req != null && Boolean.TRUE.equals(req.getPermanent())) {
            BulkDeleteResultResponse res = deleteTaskUseCase.executeBulkPermanent(req.getTaskIds(), p.getName());
            return ResponseUtils.createSuccessResponse(res.getMessage(), new TypeReference<>() {});
        }
        int deleted = deleteTaskUseCase.executeBulk(req != null ? req.getTaskIds() : null, p.getName());
        return ResponseUtils.createSuccessResponse(
                deleted + " task(s) deleted successfully",
                new TypeReference<>() {}
        );
    }

    @PostMapping("/bulk-permanent-delete")
    public ApiResponse<BulkDeleteResultResponse> permanentlyDeleteBulk(
            @RequestBody BulkTaskDeleteRequest req,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                deleteTaskUseCase.executeBulkPermanent(req != null ? req.getTaskIds() : null, p.getName()),
                new TypeReference<>() {}
        );
    }

    @DeleteMapping("/trash")
    public ApiResponse<BulkDeleteResultResponse> emptyTrash(Principal p) {
        return ResponseUtils.createSuccessResponse(
                deleteTaskUseCase.emptyTrash(p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/{id}/restore")
    public ApiResponse<TaskResponse> restoreTask(@PathVariable Long id, Principal p) {
        return ResponseUtils.createSuccessResponse(
                deleteTaskUseCase.restore(id, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/{id}/archive")
    public ApiResponse<TaskResponse> archiveTask(@PathVariable Long id, Principal p) {
        return ResponseUtils.createSuccessResponse(
                deleteTaskUseCase.archive(id, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/{id}/unarchive")
    public ApiResponse<TaskResponse> unarchiveTask(@PathVariable Long id, Principal p) {
        return ResponseUtils.createSuccessResponse(
                deleteTaskUseCase.unarchive(id, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/{id}/duplicate")
    public ApiResponse<TaskResponse> duplicateTask(@PathVariable Long id, Principal p) {
        return ResponseUtils.createSuccessResponse(
                deleteTaskUseCase.duplicate(id, p.getName()),
                new TypeReference<>() {}
        );
    }

    // ──────────────────────────────────────────────────────────────
    // TASK ASSIGNMENT & WORKFLOW ACTIONS
    // ──────────────────────────────────────────────────────────────

    @GetMapping("/{id}/assignees")
    public ApiResponse<List<TaskAssigneeDto>> getTaskAssignees(@PathVariable Long id, Principal p) {
        return ResponseUtils.createSuccessResponse(
                workspaceFeaturesService.getTaskAssignees(id, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/{id}/assign")
    public ApiResponse<TaskResponse> assignTask(
            @PathVariable Long id,
            @RequestBody TaskWorkflowActionRequest req,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                workspaceFeaturesService.assignOrReassign(id, req, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/{id}/reassign")
    public ApiResponse<TaskResponse> reassignTask(
            @PathVariable Long id,
            @RequestBody TaskWorkflowActionRequest req,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                workspaceFeaturesService.assignOrReassign(id, req, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/status")
    public ApiResponse<String> updateStatus(@RequestBody TaskUpdateStatusRequest req, Principal p) {
        return ResponseUtils.createSuccessResponse(
                updateTaskStatusUseCase.execute(req, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/{id}/accept")
    public ApiResponse<TaskResponse> acceptTask(@PathVariable Long id, Principal p) {
        return ResponseUtils.createSuccessResponse(
                updateTaskStatusUseCase.accept(id, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/{id}/submit")
    public ApiResponse<TaskResponse> submitTask(
            @PathVariable Long id,
            @RequestBody(required = false) TaskWorkflowActionRequest req,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                updateTaskStatusUseCase.submitForReview(id, req, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/{id}/approve")
    public ApiResponse<TaskResponse> approveTask(
            @PathVariable Long id,
            @RequestBody(required = false) TaskWorkflowActionRequest req,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                updateTaskStatusUseCase.approve(id, req, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/{id}/request-changes")
    public ApiResponse<TaskResponse> requestTaskChanges(
            @PathVariable Long id,
            @RequestBody TaskWorkflowActionRequest req,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                updateTaskStatusUseCase.requestChanges(id, req, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/{id}/reject")
    public ApiResponse<TaskResponse> rejectTask(
            @PathVariable Long id,
            @RequestBody TaskWorkflowActionRequest req,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                updateTaskStatusUseCase.reject(id, req, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/{id}/reopen")
    public ApiResponse<TaskResponse> reopenTask(
            @PathVariable Long id,
            @RequestBody(required = false) TaskWorkflowActionRequest req,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                updateTaskStatusUseCase.reopen(id, req, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/{id}/cancel")
    public ApiResponse<TaskResponse> cancelTask(
            @PathVariable Long id,
            @RequestBody TaskWorkflowActionRequest req,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                updateTaskStatusUseCase.cancel(id, req, p.getName()),
                new TypeReference<>() {}
        );
    }

    @GetMapping("/{id}/dependencies")
    public ApiResponse<List<TaskDependencyDto>> getDependencies(@PathVariable Long id, Principal p) {
        return ResponseUtils.createSuccessResponse(
                addTaskDependencyUseCase.listDependencies(id, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/{id}/dependencies")
    public ApiResponse<TaskDependencyDto> addDependency(
            @PathVariable Long id,
            @RequestBody Map<String, Long> body,
            Principal p) {
        Long dependsOnTaskId = body != null
                ? (body.get("dependsOnTaskId") != null ? body.get("dependsOnTaskId") : body.get("dependsOnId"))
                : null;
        return ResponseUtils.createSuccessResponse(
                addTaskDependencyUseCase.addDependency(id, dependsOnTaskId, p.getName()),
                new TypeReference<>() {}
        );
    }

    @DeleteMapping("/{id}/dependencies/{dependsOnId}")
    public ApiResponse<String> removeDependency(
            @PathVariable Long id,
            @PathVariable Long dependsOnId,
            Principal p) {
        addTaskDependencyUseCase.removeDependency(id, dependsOnId, p.getName());
        return ResponseUtils.createSuccessResponse("Dependency removed", new TypeReference<>() {});
    }

    @GetMapping("/{id}/schedule-warnings")
    public ApiResponse<List<String>> getScheduleWarnings(@PathVariable Long id, Principal p) {
        TaskResponse task = getTaskByIdUseCase.execute(id, p.getName());
        com.hrms.employee.domain.Employee viewer = accessScopeService.currentUser(p.getName());
        if (task.getAssignedToId() == null) {
            return ResponseUtils.createSuccessResponse(List.of(), new TypeReference<>() {});
        }
        return ResponseUtils.createSuccessResponse(
                calendarPolicyService.inspectSchedulingWarnings(viewer, task.getStartDate(), task.getDueDate()),
                new TypeReference<>() {}
        );
    }

    // ──────────────────────────────────────────────────────────────
    // SUBTASKS
    // ──────────────────────────────────────────────────────────────

    @GetMapping("/{id}/subtasks")
    public ApiResponse<List<TaskResponse>> getSubtasks(@PathVariable Long id, Principal p) {
        return ResponseUtils.createSuccessResponse(
                workspaceFeaturesService.getSubtasks(id, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/{id}/subtasks")
    public ApiResponse<TaskResponse> createSubtask(
            @PathVariable Long id,
            @RequestBody TaskCreateRequest req,
            Principal p) {
        req.setParentTaskId(id);
        return ResponseUtils.createSuccessResponse(
                createTaskUseCase.execute(req, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PutMapping("/{parentId}/subtasks/{subtaskId}")
    public ApiResponse<TaskResponse> updateSubtask(
            @PathVariable Long parentId,
            @PathVariable Long subtaskId,
            @RequestBody UpdateTaskRequest req,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                updateTaskUseCase.executeSubtask(parentId, subtaskId, req, p.getName()),
                new TypeReference<>() {}
        );
    }

    // ──────────────────────────────────────────────────────────────
    // DAILY REPORTS (REUSING task_submissions)
    // ──────────────────────────────────────────────────────────────

    @GetMapping("/daily-reports")
    public ApiResponse<List<TaskDailyReportResponse>> listAllDailyReports(
            @RequestParam(required = false) Long taskId,
            @RequestParam(required = false) Long employeeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate reportDate,
            @RequestParam(required = false) String status,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                taskDailyReportService.listAllAuthorized(p.getName(), taskId, employeeId, reportDate, status),
                new TypeReference<>() {}
        );
    }

    @GetMapping("/{id}/daily-reports")
    public ApiResponse<List<TaskDailyReportResponse>> listDailyReports(@PathVariable Long id, Principal p) {
        return ResponseUtils.createSuccessResponse(
                taskDailyReportService.listForTask(id, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/{id}/daily-reports")
    public ApiResponse<TaskDailyReportResponse> createDailyReport(
            @PathVariable Long id,
            @RequestBody TaskDailyReportRequest req,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                taskDailyReportService.create(id, req, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PutMapping("/daily-reports/{reportId}")
    public ApiResponse<TaskDailyReportResponse> updateDailyReport(
            @PathVariable Long reportId,
            @RequestBody TaskDailyReportRequest req,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                taskDailyReportService.update(reportId, req, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/daily-reports/{reportId}/submit")
    public ApiResponse<TaskDailyReportResponse> submitDailyReport(@PathVariable Long reportId, Principal p) {
        return ResponseUtils.createSuccessResponse(
                taskDailyReportService.submit(reportId, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping(value = "/daily-reports/{reportId}/proof", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<TaskDailyReportResponse> uploadDailyReportProof(
            @PathVariable Long reportId,
            @RequestPart("file") org.springframework.web.multipart.MultipartFile file,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                taskDailyReportService.attachProofFile(reportId, file, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/daily-reports/{reportId}/review")
    public ApiResponse<TaskDailyReportResponse> reviewDailyReport(
            @PathVariable Long reportId,
            @RequestBody TaskDailyReportReviewRequest req,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                taskDailyReportService.review(reportId, req, p.getName()),
                new TypeReference<>() {}
        );
    }

    @DeleteMapping("/daily-reports/{reportId}")
    public ApiResponse<BulkDeleteResultResponse> deleteDailyReport(@PathVariable Long reportId, Principal p) {
        return ResponseUtils.createSuccessResponse(
                taskDailyReportService.deleteReport(reportId, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/daily-reports/bulk-delete")
    public ApiResponse<BulkDeleteResultResponse> bulkDeleteDailyReports(
            @RequestBody BulkReportDeleteRequest req,
            Principal p) {
        List<Long> ids = req != null
                ? (req.getReportIds() != null ? req.getReportIds() : req.getSubmissionIds())
                : null;
        return ResponseUtils.createSuccessResponse(
                taskDailyReportService.bulkDeleteReports(ids, p.getName()),
                new TypeReference<>() {}
        );
    }

    @DeleteMapping("/daily-reports/all")
    public ApiResponse<BulkDeleteResultResponse> deleteAllDailyReports(
            @RequestParam(required = false) Long taskId,
            @RequestParam(required = false) Long employeeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate reportDate,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "false") boolean includeFinal,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                taskDailyReportService.deleteAllAuthorized(taskId, employeeId, reportDate, status, includeFinal, p.getName()),
                new TypeReference<>() {}
        );
    }

    @DeleteMapping("/{id}/daily-reports")
    public ApiResponse<BulkDeleteResultResponse> deleteAllDailyReportsForTask(
            @PathVariable Long id,
            @RequestParam(required = false) Long employeeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate reportDate,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "false") boolean includeFinal,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                taskDailyReportService.deleteAllAuthorized(id, employeeId, reportDate, status, includeFinal, p.getName()),
                new TypeReference<>() {}
        );
    }

    // ──────────────────────────────────────────────────────────────
    // COMMENTS, CHANGE REQUESTS & ACTIVITY
    // ──────────────────────────────────────────────────────────────

    @GetMapping("/{id}/comments")
    public ApiResponse<List<CommentResponse>> getComments(@PathVariable Long id, Principal p) {
        return ResponseUtils.createSuccessResponse(
                addTaskCommentUseCase.list(id, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/{id}/comments")
    public ApiResponse<String> addComment(
            @PathVariable Long id,
            @RequestBody TaskCommentRequest req,
            Principal p) {
        addTaskCommentUseCase.executeWithParent(id, req.getComment(), req.getParentCommentId(), p.getName());
        return ResponseUtils.createSuccessResponse("Comment added", new TypeReference<>() {});
    }

    @PutMapping("/comments/{commentId}")
    public ApiResponse<CommentResponse> editComment(
            @PathVariable Long commentId,
            @RequestBody TaskCommentRequest req,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                addTaskCommentUseCase.edit(commentId, req.getComment(), p.getName()),
                new TypeReference<>() {}
        );
    }

    @DeleteMapping("/comments/{commentId}")
    public ApiResponse<String> deleteComment(@PathVariable Long commentId, Principal p) {
        addTaskCommentUseCase.delete(commentId, p.getName());
        return ResponseUtils.createSuccessResponse("Comment deleted", new TypeReference<>() {});
    }

    @PostMapping("/{id}/change-request")
    public ApiResponse<String> sendChangeRequest(
            @PathVariable Long id,
            @RequestBody TaskChangeRequestDto req,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                sendChangeRequestUseCase.execute(id, req, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/{id}/change-request/approve")
    public ApiResponse<String> approveChangeRequest(@PathVariable Long id, Principal p) {
        return ResponseUtils.createSuccessResponse(
                approveChangeRequestUseCase.execute(id, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/{id}/change-request/reject")
    public ApiResponse<String> rejectChangeRequest(@PathVariable Long id, Principal p) {
        return ResponseUtils.createSuccessResponse(
                rejectChangeRequestUseCase.execute(id, p.getName()),
                new TypeReference<>() {}
        );
    }

    @GetMapping("/{id}/activity")
    public ApiResponse<List<TaskActivityResponse>> getActivity(@PathVariable Long id, Principal p) {
        return ResponseUtils.createSuccessResponse(
                workspaceFeaturesService.getTaskActivity(id, p.getName()),
                new TypeReference<>() {}
        );
    }

    // ──────────────────────────────────────────────────────────────
    // CHECKLISTS
    // ──────────────────────────────────────────────────────────────

    @GetMapping("/{id}/checklists")
    public ApiResponse<List<TaskChecklistResponse>> getChecklists(@PathVariable Long id, Principal p) {
        return ResponseUtils.createSuccessResponse(
                workspaceFeaturesService.getChecklists(id, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/{id}/checklists")
    public ApiResponse<TaskChecklistResponse> createChecklist(
            @PathVariable Long id,
            @RequestBody Map<String, String> body,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                workspaceFeaturesService.createChecklist(id, body != null ? body.get("title") : null, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/checklists/{checklistId}/items")
    public ApiResponse<TaskChecklistResponse.ChecklistItemDto> addChecklistItem(
            @PathVariable Long checklistId,
            @RequestBody Map<String, String> body,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                workspaceFeaturesService.addChecklistItem(checklistId, body != null ? body.get("title") : null, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PatchMapping("/checklist-items/{itemId}")
    public ApiResponse<TaskChecklistResponse.ChecklistItemDto> toggleChecklistItem(
            @PathVariable Long itemId,
            @RequestBody(required = false) Map<String, Boolean> body,
            Principal p) {
        Boolean completed = body != null ? body.get("isCompleted") : null;
        return ResponseUtils.createSuccessResponse(
                workspaceFeaturesService.toggleChecklistItem(itemId, completed, p.getName()),
                new TypeReference<>() {}
        );
    }

    // ──────────────────────────────────────────────────────────────
    // DASHBOARD, CALENDAR, NOTIFICATIONS, SAVED VIEWS & REPORTS
    // ──────────────────────────────────────────────────────────────

    @GetMapping("/dashboard/overview")
    public ApiResponse<TaskDashboardOverviewResponse> dashboardOverview(
            @RequestParam(required = false) Long branchId,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) Long managerId,
            @RequestParam(required = false, defaultValue = "false") boolean onlyMine,
            @RequestParam(defaultValue = "15") int activityLimit,
            @RequestParam(defaultValue = "14") int upcomingDays,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                taskDashboardService.getOverview(
                        p.getName(), branchId, departmentId, managerId, onlyMine, activityLimit, upcomingDays),
                new TypeReference<>() {}
        );
    }

    @GetMapping("/dashboard/summary")
    public ApiResponse<TaskDashboardSummaryResponse> dashboardSummary(
            @RequestParam(required = false) Long branchId,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) Long managerId,
            @RequestParam(required = false, defaultValue = "false") boolean onlyMine,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                taskDashboardService.getSummary(p.getName(), branchId, departmentId, managerId, onlyMine),
                new TypeReference<>() {}
        );
    }

    @GetMapping("/dashboard/workload")
    public ApiResponse<List<TaskWorkloadItemResponse>> dashboardWorkload(
            @RequestParam(required = false) Long branchId,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false, defaultValue = "false") boolean onlyMine,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                taskDashboardService.getWorkload(p.getName(), branchId, departmentId, onlyMine),
                new TypeReference<>() {}
        );
    }

    @GetMapping("/dashboard/recent-activity")
    public ApiResponse<List<TaskActivityResponse>> dashboardRecentActivity(
            @RequestParam(defaultValue = "15") int limit,
            @RequestParam(required = false, defaultValue = "false") boolean onlyMine,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                taskDashboardService.getRecentActivity(p.getName(), limit, onlyMine),
                new TypeReference<>() {}
        );
    }

    @GetMapping("/dashboard/upcoming")
    public ApiResponse<List<TaskResponse>> dashboardUpcoming(
            @RequestParam(defaultValue = "14") int days,
            @RequestParam(required = false, defaultValue = "false") boolean onlyMine,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                taskDashboardService.getUpcomingDeadlines(p.getName(), days, onlyMine),
                new TypeReference<>() {}
        );
    }

    @GetMapping("/calendar")
    public ApiResponse<TaskCalendarResponse> getCalendar(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long employeeId,
            @RequestParam(required = false) Long departmentId,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                workspaceFeaturesService.getCalendar(p.getName(), from, to, employeeId, departmentId),
                new TypeReference<>() {}
        );
    }

    @GetMapping("/leave-overlap-check")
    public ApiResponse<LeaveOverlapCheckResponse> checkLeaveOverlap(
            @RequestParam Long employeeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                deadlineCalculationService.checkEmployeeLeaveOverlap(employeeId, startDate, endDate, p.getName()),
                new TypeReference<>() {}
        );
    }

    @GetMapping("/deadline-extensions/pending")
    public ApiResponse<List<TaskDeadlineExtensionDto>> getPendingDeadlineExtensions(Principal p) {
        return ResponseUtils.createSuccessResponse(
                deadlineCalculationService.getPendingExtensions(p.getName()),
                new TypeReference<>() {}
        );
    }

    @GetMapping("/{id}/deadline-extensions")
    public ApiResponse<List<TaskDeadlineExtensionDto>> getTaskDeadlineExtensions(@PathVariable Long id, Principal p) {
        return ResponseUtils.createSuccessResponse(
                deadlineCalculationService.getExtensionHistory(id, p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/deadline-extensions/{extId}/apply")
    public ApiResponse<TaskDeadlineExtensionDto> applyDeadlineExtension(
            @PathVariable Long extId,
            @RequestBody(required = false) Map<String, String> body,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                deadlineCalculationService.applyPendingExtension(
                        extId,
                        body != null ? body.get("reason") : null,
                        body != null ? body.get("revisedDueDate") : null,
                        p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/deadline-extensions/{extId}/dismiss")
    public ApiResponse<TaskDeadlineExtensionDto> dismissDeadlineExtension(
            @PathVariable Long extId,
            @RequestBody(required = false) Map<String, String> body,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                deadlineCalculationService.dismissPendingExtension(extId, body != null ? body.get("reason") : null, p.getName()),
                new TypeReference<>() {}
        );
    }

    @GetMapping("/leave-extension-policy")
    public ApiResponse<Map<String, Object>> getLeaveExtensionPolicy(Principal p) {
        accessScopeService.currentUser(p.getName());
        return ResponseUtils.createSuccessResponse(
                Map.of("autoExtensionEnabled", deadlineCalculationService.isAutoExtensionEnabled()),
                new TypeReference<>() {}
        );
    }

    @PutMapping("/leave-extension-policy")
    public ApiResponse<Map<String, Object>> updateLeaveExtensionPolicy(
            @RequestBody Map<String, Object> body,
            Principal p) {
        boolean enabled = body != null && Boolean.TRUE.equals(body.get("autoExtensionEnabled"));
        deadlineCalculationService.setAutoExtensionEnabled(enabled, p.getName());
        return ResponseUtils.createSuccessResponse(
                Map.of("autoExtensionEnabled", deadlineCalculationService.isAutoExtensionEnabled()),
                new TypeReference<>() {}
        );
    }

    @GetMapping("/notifications")
    public ApiResponse<List<TaskNotificationResponse>> getNotifications(
            @RequestParam(defaultValue = "20") int limit,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                workspaceFeaturesService.getNotifications(p.getName(), limit),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/notifications/{notificationId}/read")
    public ApiResponse<String> markNotificationRead(@PathVariable Long notificationId, Principal p) {
        workspaceFeaturesService.markNotificationRead(notificationId, p.getName());
        return ResponseUtils.createSuccessResponse("Notification marked read", new TypeReference<>() {});
    }

    @PostMapping("/notifications/read-all")
    public ApiResponse<String> markAllNotificationsRead(Principal p) {
        int count = workspaceFeaturesService.markAllNotificationsRead(p.getName());
        return ResponseUtils.createSuccessResponse(count + " notification(s) marked read", new TypeReference<>() {});
    }

    @GetMapping("/views")
    public ApiResponse<List<TaskSavedViewResponse>> getSavedViews(Principal p) {
        return ResponseUtils.createSuccessResponse(
                workspaceFeaturesService.getSavedViews(p.getName()),
                new TypeReference<>() {}
        );
    }

    @PostMapping("/views")
    public ApiResponse<TaskSavedViewResponse> saveView(@RequestBody TaskSavedViewRequest req, Principal p) {
        return ResponseUtils.createSuccessResponse(
                workspaceFeaturesService.saveView(req, p.getName()),
                new TypeReference<>() {}
        );
    }

    @DeleteMapping("/views/{viewId}")
    public ApiResponse<String> deleteView(@PathVariable Long viewId, Principal p) {
        workspaceFeaturesService.deleteView(viewId, p.getName());
        return ResponseUtils.createSuccessResponse("View deleted", new TypeReference<>() {});
    }

    @GetMapping("/reports")
    public ApiResponse<TaskReportResponse> getReports(
            @RequestParam(required = false) Long branchId,
            @RequestParam(required = false) Long departmentId,
            Principal p) {
        return ResponseUtils.createSuccessResponse(
                workspaceFeaturesService.getReports(p.getName(), branchId, departmentId),
                new TypeReference<>() {}
        );
    }

    @GetMapping("/reports/export")
    public ResponseEntity<byte[]> exportReportsCsv(
            @RequestParam(required = false) Long branchId,
            @RequestParam(required = false) Long departmentId,
            Principal p) {
        String csv = workspaceFeaturesService.exportReportsCsv(p.getName(), branchId, departmentId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("hrms-tasks-report.csv").build().toString())
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }

    @GetMapping("/stats/{employeeId}")
    public ResponseEntity<EmployeeTaskStatsResponse> getStats(
            @PathVariable Long employeeId,
            Principal p) {
        return ResponseEntity.ok(
                getEmployeeTaskStatsUseCase.execute(employeeId, p != null ? p.getName() : null)
        );
    }
}
