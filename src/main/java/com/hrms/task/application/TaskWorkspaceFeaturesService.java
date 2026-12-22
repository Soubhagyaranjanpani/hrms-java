package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.leave.domain.Holiday;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.infrastructure.HolidayRepository;
import com.hrms.leave.infrastructure.LeaveRepository;
import com.hrms.task.domain.*;
import com.hrms.task.dto.*;
import com.hrms.task.infrastructure.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
public class TaskWorkspaceFeaturesService {

    private final TaskRepository taskRepo;
    private final AccessScopeService scope;
    private final CreateTaskUseCase createTaskUseCase;
    private final UpdateTaskUseCase updateTaskUseCase;
    private final TaskDashboardService dashboardService;
    private final TaskAssignmentRepository assignmentRepo;
    private final TaskActivityLogRepository activityRepo;
    private final TaskNotificationRepository notificationRepo;
    private final TaskSavedViewRepository savedViewRepo;
    private final TaskChecklistRepository checklistRepo;
    private final TaskChecklistItemRepository checklistItemRepo;
    private final LeaveRepository leaveRepo;
    private final HolidayRepository holidayRepo;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.hrms.attendance.application.AttendanceCalendarSupport calendarSupport;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.hrms.attendance.infrastructure.AttendancePolicyRepository attendancePolicyRepo;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private TaskDeadlineCalculationService deadlineCalculationService;

    @Transactional(readOnly = true)
    public List<TaskResponse> getSubtasks(Long parentTaskId, String email) {
        Task parent = taskRepo.findActiveById(parentTaskId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found"));
        Employee viewer = scope.currentUser(email);
        scope.assertCanViewTask(viewer, parent);

        List<Task> subs = taskRepo.findByParentTaskIdAndIsDeletedFalse(parentTaskId).stream()
                .filter(s -> scope.canViewTask(viewer, s))
                .toList();
        return createTaskUseCase.mapToResponseBatch(subs);
    }

    @Transactional(readOnly = true)
    public List<TaskAssigneeDto> getTaskAssignees(Long taskId, String email) {
        Task task = taskRepo.findActiveById(taskId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found"));
        Employee viewer = scope.currentUser(email);
        scope.assertCanViewTask(viewer, task);

        List<TaskAssignment> assignments = assignmentRepo
                .findByTask_IdAndIsActiveTrueOrderByIsPrimaryDescAssignedAtAsc(taskId);
        if (!assignments.isEmpty()) {
            return assignments.stream().map(a -> {
                Employee e = a.getAssignee();
                return new TaskAssigneeDto(
                        e.getId(),
                        e.getEmployeeCode(),
                        e.getFullName(),
                        e.getEmail(),
                        e.getRole() != null ? e.getRole().getName() : null,
                        e.getDepartment() != null ? e.getDepartment().getName() : null,
                        Boolean.TRUE.equals(a.getIsPrimary()),
                        a.getAssignmentStatus(),
                        a.getProgressPercent(),
                        a.getAssignedAt(),
                        a.getAcceptedAt()
                );
            }).toList();
        }
        if (task.getAssignedTo() != null) {
            Employee e = task.getAssignedTo();
            return List.of(new TaskAssigneeDto(
                    e.getId(), e.getEmployeeCode(), e.getFullName(), e.getEmail(),
                    e.getRole() != null ? e.getRole().getName() : null,
                    e.getDepartment() != null ? e.getDepartment().getName() : null,
                    true,
                    task.getStatus() != null ? task.getStatus().name() : null,
                    task.getProgress(),
                    task.getCreatedAt(),
                    task.getAcceptedAt()
            ));
        }
        return List.of();
    }

    @Transactional
    public TaskResponse assignOrReassign(Long taskId, TaskWorkflowActionRequest req, String email) {
        if (req == null) throw scope.badRequest("Assignment request is required");
        UpdateTaskRequest update = new UpdateTaskRequest();
        if (req.getAssigneeIds() != null && !req.getAssigneeIds().isEmpty()) {
            update.setAssignedToIds(req.getAssigneeIds());
        } else if (req.getAssigneeId() != null) {
            update.setAssignedToId(req.getAssigneeId());
        } else {
            throw scope.badRequest("assigneeId or assigneeIds is required");
        }
        return updateTaskUseCase.execute(taskId, update, email);
    }

    @Transactional(readOnly = true)
    public List<TaskActivityResponse> getTaskActivity(Long taskId, String email) {
        Task task = taskRepo.findActiveById(taskId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found"));
        Employee viewer = scope.currentUser(email);
        scope.assertCanViewTask(viewer, task);

        String code = StringUtils.hasText(task.getTaskCode())
                ? task.getTaskCode()
                : String.format("TSK-%04d", task.getId());

        return activityRepo.findByTaskIdOrderByCreatedAtDesc(taskId).stream()
                .map(l -> {
                    TaskActivityResponse dto = new TaskActivityResponse();
                    dto.setId(l.getId());
                    dto.setTaskId(l.getTaskId());
                    dto.setTaskCode(code);
                    dto.setTaskTitle(task.getTitle());
                    dto.setActorId(l.getActorId());
                    dto.setActorName(l.getActorName());
                    dto.setAction(l.getAction());
                    dto.setActionType(l.getActionType());
                    dto.setFieldName(l.getFieldName());
                    dto.setOldValue(l.getOldValue());
                    dto.setNewValue(l.getNewValue());
                    dto.setDescription(l.getDescription());
                    dto.setCreatedAt(l.getCreatedAt());
                    return dto;
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TaskNotificationResponse> getNotifications(String email, int limit) {
        Employee viewer = scope.currentUser(email);
        int safeLimit = Math.min(50, Math.max(1, limit));
        return notificationRepo.findByRecipientIdOrderByCreatedAtDesc(viewer.getId(), PageRequest.of(0, safeLimit))
                .stream()
                .map(n -> {
                    TaskNotificationResponse dto = new TaskNotificationResponse();
                    dto.setId(n.getId());
                    dto.setTaskId(n.getTaskId());
                    dto.setRecipientId(n.getRecipientId());
                    dto.setTriggeredById(n.getTriggeredById());
                    dto.setNotificationType(n.getNotificationType());
                    dto.setTitle(n.getTitle());
                    dto.setMessage(n.getMessage());
                    dto.setIsRead(Boolean.TRUE.equals(n.getIsRead()));
                    dto.setCreatedAt(n.getCreatedAt());
                    dto.setReadAt(n.getReadAt());
                    return dto;
                })
                .toList();
    }

    @Transactional
    public void markNotificationRead(Long notificationId, String email) {
        Employee viewer = scope.currentUser(email);
        TaskNotification n = notificationRepo.findById(notificationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Notification not found"));
        if (!viewer.getId().equals(n.getRecipientId())) {
            throw scope.forbidden("You cannot modify another user's notification");
        }
        if (!Boolean.TRUE.equals(n.getIsRead())) {
            n.setIsRead(true);
            n.setReadAt(LocalDateTime.now());
            notificationRepo.save(n);
        }
    }

    @Transactional
    public int markAllNotificationsRead(String email) {
        Employee viewer = scope.currentUser(email);
        List<TaskNotification> unread = notificationRepo.findByRecipientIdAndIsReadFalse(viewer.getId());
        LocalDateTime now = LocalDateTime.now();
        unread.forEach(n -> {
            n.setIsRead(true);
            n.setReadAt(now);
        });
        notificationRepo.saveAll(unread);
        return unread.size();
    }

    @Transactional(readOnly = true)
    public List<TaskSavedViewResponse> getSavedViews(String email) {
        Employee viewer = scope.currentUser(email);
        return savedViewRepo.findAccessibleViews(viewer.getId()).stream()
                .map(this::mapView)
                .toList();
    }

    @Transactional
    public TaskSavedViewResponse saveView(TaskSavedViewRequest req, String email) {
        if (req == null || !StringUtils.hasText(req.getName())) {
            throw scope.badRequest("View name is required");
        }
        Employee actor = scope.currentUser(email);
        LocalDateTime now = LocalDateTime.now();
        TaskSavedView v = new TaskSavedView();
        v.setOwnerId(actor.getId());
        v.setName(req.getName().trim());
        v.setViewType(StringUtils.hasText(req.getViewType()) ? req.getViewType().toUpperCase() : "LIST");
        v.setIsShared(Boolean.TRUE.equals(req.getIsShared()) && scope.isAdmin(actor));
        v.setIsDefault(Boolean.TRUE.equals(req.getIsDefault()));
        v.setConfigJson(req.getConfigJson());
        v.setCreatedAt(now);
        v.setUpdatedAt(now);
        return mapView(savedViewRepo.save(v));
    }

    @Transactional
    public void deleteView(Long viewId, String email) {
        Employee actor = scope.currentUser(email);
        TaskSavedView v = savedViewRepo.findById(viewId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Saved view not found"));
        if (!actor.getId().equals(v.getOwnerId()) && !scope.isAdmin(actor)) {
            throw scope.forbidden("You can only delete your own saved views");
        }
        savedViewRepo.delete(v);
    }

    @Transactional(readOnly = true)
    public List<TaskChecklistResponse> getChecklists(Long taskId, String email) {
        Task task = taskRepo.findActiveById(taskId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found"));
        Employee viewer = scope.currentUser(email);
        scope.assertCanViewTask(viewer, task);

        List<TaskChecklist> lists = checklistRepo.findByTaskIdOrderByPositionAscIdAsc(taskId);
        if (lists.isEmpty()) return List.of();
        List<Long> clIds = lists.stream().map(TaskChecklist::getId).toList();
        Map<Long, List<TaskChecklistResponse.ChecklistItemDto>> itemsByList = new HashMap<>();
        for (TaskChecklistItem item : checklistItemRepo.findByChecklistIdInOrderByPositionAscIdAsc(clIds)) {
            TaskChecklistResponse.ChecklistItemDto dto = new TaskChecklistResponse.ChecklistItemDto();
            dto.setId(item.getId());
            dto.setChecklistId(item.getChecklistId());
            dto.setTitle(item.getTitle());
            dto.setIsCompleted(Boolean.TRUE.equals(item.getIsCompleted()));
            dto.setCompletedAt(item.getCompletedAt());
            dto.setCompletedById(item.getCompletedById());
            itemsByList.computeIfAbsent(item.getChecklistId(), k -> new ArrayList<>()).add(dto);
        }

        return lists.stream().map(cl -> {
            TaskChecklistResponse res = new TaskChecklistResponse();
            res.setId(cl.getId());
            res.setTaskId(cl.getTaskId());
            res.setTitle(cl.getTitle());
            res.setIsCompleted(Boolean.TRUE.equals(cl.getIsCompleted()));
            res.setCreatedAt(cl.getCreatedAt());
            res.setItems(itemsByList.getOrDefault(cl.getId(), List.of()));
            return res;
        }).toList();
    }

    @Transactional
    public TaskChecklistResponse createChecklist(Long taskId, String title, String email) {
        if (!StringUtils.hasText(title)) throw scope.badRequest("Checklist title is required");
        Task task = taskRepo.findActiveById(taskId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found"));
        Employee actor = scope.currentUser(email);
        scope.assertNotHrReadOnly(actor);
        if (!scope.canReviewTask(actor, task) && !scope.isAssignedToTask(actor, task)) {
            throw scope.forbidden("You cannot add a checklist to this task");
        }
        TaskChecklist cl = new TaskChecklist();
        cl.setTaskId(taskId);
        cl.setTitle(title.trim());
        cl.setCreatedById(actor.getId());
        cl.setIsCompleted(false);
        cl.setPosition(0.0);
        cl.setCreatedAt(LocalDateTime.now());
        TaskChecklist saved = checklistRepo.save(cl);

        TaskChecklistResponse res = new TaskChecklistResponse();
        res.setId(saved.getId());
        res.setTaskId(saved.getTaskId());
        res.setTitle(saved.getTitle());
        res.setIsCompleted(false);
        res.setCreatedAt(saved.getCreatedAt());
        res.setItems(List.of());
        return res;
    }

    @Transactional
    public TaskChecklistResponse.ChecklistItemDto addChecklistItem(Long checklistId, String title, String email) {
        if (!StringUtils.hasText(title)) throw scope.badRequest("Checklist item title is required");
        TaskChecklist cl = checklistRepo.findById(checklistId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Checklist not found"));
        Task task = taskRepo.findActiveById(cl.getTaskId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found"));
        Employee actor = scope.currentUser(email);
        scope.assertNotHrReadOnly(actor);
        if (!scope.canReviewTask(actor, task) && !scope.isAssignedToTask(actor, task)) {
            throw scope.forbidden("You cannot modify this checklist");
        }
        TaskChecklistItem item = new TaskChecklistItem();
        item.setChecklistId(checklistId);
        item.setTitle(title.trim());
        item.setIsCompleted(false);
        item.setPosition(0.0);
        TaskChecklistItem saved = checklistItemRepo.save(item);

        TaskChecklistResponse.ChecklistItemDto dto = new TaskChecklistResponse.ChecklistItemDto();
        dto.setId(saved.getId());
        dto.setChecklistId(saved.getChecklistId());
        dto.setTitle(saved.getTitle());
        dto.setIsCompleted(false);
        return dto;
    }

    @Transactional
    public TaskChecklistResponse.ChecklistItemDto toggleChecklistItem(Long itemId, Boolean completed, String email) {
        TaskChecklistItem item = checklistItemRepo.findById(itemId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Checklist item not found"));
        TaskChecklist cl = checklistRepo.findById(item.getChecklistId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Checklist not found"));
        Task task = taskRepo.findActiveById(cl.getTaskId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found"));
        Employee actor = scope.currentUser(email);
        scope.assertNotHrReadOnly(actor);
        if (!scope.canReviewTask(actor, task) && !scope.isAssignedToTask(actor, task)) {
            throw scope.forbidden("You cannot modify this checklist item");
        }

        boolean next = completed != null ? completed : !Boolean.TRUE.equals(item.getIsCompleted());
        item.setIsCompleted(next);
        item.setCompletedAt(next ? LocalDateTime.now() : null);
        item.setCompletedById(next ? actor.getId() : null);
        TaskChecklistItem saved = checklistItemRepo.save(item);

        TaskChecklistResponse.ChecklistItemDto dto = new TaskChecklistResponse.ChecklistItemDto();
        dto.setId(saved.getId());
        dto.setChecklistId(saved.getChecklistId());
        dto.setTitle(saved.getTitle());
        dto.setIsCompleted(saved.getIsCompleted());
        dto.setCompletedAt(saved.getCompletedAt());
        dto.setCompletedById(saved.getCompletedById());
        return dto;
    }

    @Transactional(readOnly = true)
    public TaskCalendarResponse getCalendar(
            String email, LocalDate from, LocalDate to, Long employeeId, Long departmentId) {
        Employee viewer = scope.currentUser(email);
        LocalDate start = from != null ? from : LocalDate.now().withDayOfMonth(1);
        LocalDate end = to != null ? to : start.plusMonths(1).minusDays(1);

        List<Task> tasks = dashboardService.loadAuthorizedActiveTasks(viewer, null, departmentId, null)
                .stream()
                .filter(t -> employeeId == null
                        || (t.getAssignedTo() != null && employeeId.equals(t.getAssignedTo().getId())))
                .filter(t -> {
                    LocalDate tStart = t.getStartDate() != null ? t.getStartDate().toLocalDate()
                            : (t.getDueDate() != null ? t.getDueDate().toLocalDate() : null);
                    LocalDate tEnd = t.getDueDate() != null ? t.getDueDate().toLocalDate() : tStart;
                    if (tStart == null) return false;
                    return !tEnd.isBefore(start) && !tStart.isAfter(end);
                })
                .toList();

        Set<Long> visibleEmpIds = new HashSet<>();
        scope.visibleEmployees(viewer).forEach(e -> visibleEmpIds.add(e.getId()));
        visibleEmpIds.add(viewer.getId());

        List<TaskCalendarResponse.CalendarLeaveBlock> leaves = leaveRepo.findOverlappingLeaves(start, end)
                .stream()
                .filter(l -> l.getStatus() == LeaveStatus.APPROVED)
                .filter(l -> l.getEmployee() != null && (scope.isPrivileged(viewer) || visibleEmpIds.contains(l.getEmployee().getId())))
                .filter(l -> employeeId == null || employeeId.equals(l.getEmployee().getId()))
                .filter(l -> departmentId == null || (l.getEmployee().getDepartment() != null
                        && departmentId.equals(l.getEmployee().getDepartment().getId())))
                .map(l -> {
                    TaskCalendarResponse.CalendarLeaveBlock b = new TaskCalendarResponse.CalendarLeaveBlock();
                    b.setEmployeeId(l.getEmployee().getId());
                    b.setEmployeeName(l.getEmployee().getFullName());
                    b.setStartDate(l.getStartDate());
                    b.setEndDate(l.getEndDate());
                    b.setHalfDay(Boolean.TRUE.equals(l.getIsHalfDay()));
                    // Privacy: expose only generic leave label / type, never private leave reason!
                    b.setLeaveType(l.getLeaveType() != null ? l.getLeaveType().getName() : "Approved Leave");
                    return b;
                })
                .toList();

        List<TaskCalendarResponse.CalendarHoliday> holidays = holidayRepo.findByDateBetween(start, end)
                .stream()
                .filter(h -> !Boolean.TRUE.equals(h.getIsDeleted()) && !Boolean.FALSE.equals(h.getIsActive()))
                .map(h -> {
                    TaskCalendarResponse.CalendarHoliday ch = new TaskCalendarResponse.CalendarHoliday();
                    ch.setId(h.getId());
                    ch.setName(h.getName());
                    ch.setDate(h.getDate());
                    return ch;
                })
                .toList();

        List<LocalDate> weeklyOffDates = new ArrayList<>();
        com.hrms.attendance.domain.AttendancePolicy activePolicy = attendancePolicyRepo != null
                ? attendancePolicyRepo.findFirstByIsActiveTrueOrderByIdDesc().orElse(null)
                : null;
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            boolean isOff = calendarSupport != null
                    ? calendarSupport.isWeeklyOff(d, activePolicy, viewer)
                    : (d.getDayOfWeek().getValue() >= 6);
            if (isOff) weeklyOffDates.add(d);
        }

        TaskCalendarResponse res = new TaskCalendarResponse();
        res.setFrom(start);
        res.setTo(end);
        res.setTasks(createTaskUseCase.mapToResponseBatch(tasks));
        res.setApprovedLeaves(leaves);
        res.setHolidays(holidays);
        res.setWeeklyOffDates(weeklyOffDates);
        if (deadlineCalculationService != null) {
            res.setPendingExtensions(deadlineCalculationService.getPendingExtensions(email));
        }
        return res;
    }

    @Transactional(readOnly = true)
    public TaskReportResponse getReports(String email, Long branchId, Long departmentId) {
        Employee viewer = scope.currentUser(email);
        List<Task> scopedAll = dashboardService.loadAuthorizedActiveTasks(viewer, branchId, departmentId, null);
        TaskDashboardSummaryResponse summary = dashboardService.buildSummaryFromTasks(viewer, scopedAll);
        List<TaskWorkloadItemResponse> workload = dashboardService.buildWorkloadFromTasks(viewer, scopedAll, false);
        List<Task> tasks = scopedAll.stream()
                .filter(t -> t.getParentTask() == null)
                .toList();

        LocalDateTime now = LocalDateTime.now();
        Map<String, List<Task>> byDept = new LinkedHashMap<>();
        Map<String, Long> deptIds = new HashMap<>();
        for (Task t : tasks) {
            String dName = t.getDepartment() != null ? t.getDepartment().getName() : "Unassigned";
            if (t.getDepartment() != null) deptIds.put(dName, t.getDepartment().getId());
            byDept.computeIfAbsent(dName, k -> new ArrayList<>()).add(t);
        }

        List<TaskReportResponse.DepartmentReportRow> deptRows = byDept.entrySet().stream()
                .map(e -> {
                    TaskReportResponse.DepartmentReportRow row = new TaskReportResponse.DepartmentReportRow();
                    row.setDepartmentId(deptIds.get(e.getKey()));
                    row.setDepartmentName(e.getKey());
                    List<Task> list = e.getValue();
                    long total = list.size();
                    long completed = list.stream().filter(t -> t.getStatus() == TaskStatus.COMPLETED).count();
                    long inProg = list.stream().filter(t -> t.getStatus() == TaskStatus.IN_PROGRESS).count();
                    long overdue = list.stream().filter(t -> t.getDueDate() != null
                            && t.getDueDate().isBefore(now)
                            && t.getStatus() != null
                            && !t.getStatus().isClosedOrNonActionable()).count();
                    long eligible = list.stream().filter(t -> t.getStatus() != null
                            && !t.getStatus().isTerminalExcludedFromEligibility()).count();
                    row.setTotalTasks(total);
                    row.setCompletedTasks(completed);
                    row.setInProgressTasks(inProg);
                    row.setOverdueTasks(overdue);
                    row.setCompletionRate(eligible > 0 ? (int) Math.round((completed * 100.0) / eligible) : 0);
                    return row;
                })
                .sorted(Comparator.comparing(TaskReportResponse.DepartmentReportRow::getDepartmentName))
                .toList();

        Map<String, Long> priorityMap = new LinkedHashMap<>();
        for (TaskPriority p : TaskPriority.values()) {
            priorityMap.put(p.name(), tasks.stream().filter(t -> t.getPriority() == p).count());
        }

        TaskReportResponse report = new TaskReportResponse();
        report.setSummary(summary);
        report.setDepartmentBreakdown(deptRows);
        report.setEmployeeWorkload(workload);
        report.setPriorityBreakdown(priorityMap);
        return report;
    }

    @Transactional(readOnly = true)
    public String exportReportsCsv(String email, Long branchId, Long departmentId) {
        Employee viewer = scope.currentUser(email);
        List<Task> tasks = dashboardService.loadAuthorizedActiveTasks(viewer, branchId, departmentId, null)
                .stream()
                .sorted(Comparator.comparing(Task::getId))
                .toList();

        StringBuilder sb = new StringBuilder();
        sb.append("Task Code,Title,Type,Status,Priority,Progress %,Assignee,Assigned By,Department,Branch,Start Date,Due Date,Estimated Hours,Actual Hours\n");
        for (Task t : tasks) {
            String code = StringUtils.hasText(t.getTaskCode()) ? t.getTaskCode() : String.format("TSK-%04d", t.getId());
            sb.append(csv(code)).append(',')
              .append(csv(t.getTitle())).append(',')
              .append(csv(t.getParentTask() != null ? "Subtask" : "Parent")).append(',')
              .append(csv(t.getStatus() != null ? t.getStatus().name() : "")).append(',')
              .append(csv(t.getPriority() != null ? t.getPriority().name() : "")).append(',')
              .append(t.getProgress() != null ? t.getProgress() : 0).append(',')
              .append(csv(t.getAssignedTo() != null ? t.getAssignedTo().getFullName() : "Unassigned")).append(',')
              .append(csv(t.getAssignedBy() != null ? t.getAssignedBy().getFullName() : "")).append(',')
              .append(csv(t.getDepartment() != null ? t.getDepartment().getName() : "")).append(',')
              .append(csv(t.getBranch() != null ? t.getBranch().getName() : "")).append(',')
              .append(csv(t.getStartDate() != null ? t.getStartDate().toLocalDate().toString() : "")).append(',')
              .append(csv(t.getDueDate() != null ? t.getDueDate().toLocalDate().toString() : "")).append(',')
              .append(t.getEstimatedHours() != null ? t.getEstimatedHours() : 0).append(',')
              .append(t.getActualHours() != null ? t.getActualHours() : 0)
              .append('\n');
        }
        return sb.toString();
    }

    private String csv(String v) {
        if (v == null) return "";
        String clean = v.replace("\"", "\"\"");
        return "\"" + clean + "\"";
    }

    private TaskSavedViewResponse mapView(TaskSavedView v) {
        TaskSavedViewResponse dto = new TaskSavedViewResponse();
        dto.setId(v.getId());
        dto.setOwnerId(v.getOwnerId());
        dto.setName(v.getName());
        dto.setViewType(v.getViewType());
        dto.setIsShared(Boolean.TRUE.equals(v.getIsShared()));
        dto.setIsDefault(Boolean.TRUE.equals(v.getIsDefault()));
        dto.setConfigJson(v.getConfigJson());
        dto.setCreatedAt(v.getCreatedAt());
        dto.setUpdatedAt(v.getUpdatedAt());
        return dto;
    }
}
