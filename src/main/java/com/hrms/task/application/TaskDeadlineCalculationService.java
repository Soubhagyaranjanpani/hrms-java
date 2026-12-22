package com.hrms.task.application;

import com.hrms.attendance.application.AttendanceCalendarSupport;
import com.hrms.attendance.application.ShiftPolicyService;
import com.hrms.attendance.domain.AttendancePolicy;
import com.hrms.attendance.infrastructure.AttendancePolicyRepository;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.Holiday;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.infrastructure.LeaveRepository;
import com.hrms.task.domain.*;
import com.hrms.task.dto.LeaveOverlapCheckResponse;
import com.hrms.task.dto.TaskDeadlineExtensionDto;
import com.hrms.task.infrastructure.TaskAssignmentRepository;
import com.hrms.task.infrastructure.TaskDeadlineExtensionRepository;
import com.hrms.task.infrastructure.TaskRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Authoritative backend service for Leave-Task calendar & deadline calculation:
 * - Calculates scheduled working days, available working hours (including half-day leaves),
 *   employee shift duration, weekly offs, and branch/company holidays.
 * - Detects leave overlaps prior to task assignment and computes suggested extended deadlines.
 * - Processes post-approval leave events idempotently (supports auto-extension policy OR manager confirmation).
 * - Never double-extends the same leave, never counts holidays/weekends twice, and preserves history.
 */
@Service
public class TaskDeadlineCalculationService {

    private static final double DEFAULT_SHIFT_HOURS = 8.0;
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH);
    private static final List<String> ACTIVE_EXTENSION_STATUSES = List.of("PENDING", "APPLIED", "AUTO_APPLIED");

    private final EmployeeRepository employeeRepo;
    private final TaskRepository taskRepo;
    private final TaskAssignmentRepository assignmentRepo;
    private final TaskDeadlineExtensionRepository extensionRepo;
    private final AttendancePolicyRepository attendancePolicyRepo;
    private final AttendanceCalendarSupport calendarSupport;
    private final ShiftPolicyService shiftPolicyService;
    private final LeaveRepository leaveRepo;
    private final AccessScopeService scope;
    private final TaskActivityService activityService;
    private final TaskNotificationService notificationService;
    private final TaskPerformanceService performanceService;

    private volatile boolean autoExtensionEnabled;

    @Autowired
    public TaskDeadlineCalculationService(
            EmployeeRepository employeeRepo,
            TaskRepository taskRepo,
            TaskAssignmentRepository assignmentRepo,
            TaskDeadlineExtensionRepository extensionRepo,
            AttendancePolicyRepository attendancePolicyRepo,
            AttendanceCalendarSupport calendarSupport,
            ShiftPolicyService shiftPolicyService,
            LeaveRepository leaveRepo,
            AccessScopeService scope,
            TaskActivityService activityService,
            TaskNotificationService notificationService,
            TaskPerformanceService performanceService,
            @Value("${hrms.task.leave-auto-extension-enabled:false}") boolean autoExtensionEnabled) {
        this.employeeRepo = employeeRepo;
        this.taskRepo = taskRepo;
        this.assignmentRepo = assignmentRepo;
        this.extensionRepo = extensionRepo;
        this.attendancePolicyRepo = attendancePolicyRepo;
        this.calendarSupport = calendarSupport;
        this.shiftPolicyService = shiftPolicyService;
        this.leaveRepo = leaveRepo;
        this.scope = scope;
        this.activityService = activityService;
        this.notificationService = notificationService;
        this.performanceService = performanceService;
        this.autoExtensionEnabled = autoExtensionEnabled;
    }

    public boolean isAutoExtensionEnabled() {
        return autoExtensionEnabled;
    }

    public void setAutoExtensionEnabled(boolean enabled, String actorEmail) {
        if (scope != null && actorEmail != null) {
            Employee actor = scope.currentUser(actorEmail);
            if (scope.roleOf(actor) != RoleType.ADMIN) {
                throw scope.forbidden("Only Admin can update automatic leave extension policy");
            }
        }
        this.autoExtensionEnabled = enabled;
    }

    public double resolveDailyShiftHours(AttendancePolicy policy) {
        if (shiftPolicyService != null) {
            try {
                ShiftPolicyService.ResolvedShift shift = shiftPolicyService.resolveEffectiveShift(null, policy);
                if (shift != null && shift.durationHours() > 0) {
                    return round2(shift.durationHours());
                }
            } catch (Exception ignored) {
                // fallback cleanly
            }
        }
        return DEFAULT_SHIFT_HOURS;
    }

    public String resolveShiftName(AttendancePolicy policy) {
        if (shiftPolicyService != null) {
            try {
                ShiftPolicyService.ResolvedShift shift = shiftPolicyService.resolveEffectiveShift(null, policy);
                if (shift != null && StringUtils.hasText(shift.name())) {
                    return shift.name();
                }
            } catch (Exception ignored) {
                // fallback cleanly
            }
        }
        return "General Shift (8h)";
    }

    public int calculateWorkingDays(Employee employee, LocalDate start, LocalDate end) {
        if (start == null || end == null || end.isBefore(start)) {
            return 0;
        }
        AttendancePolicy policy = getActivePolicyOrNull();
        List<Holiday> holidays = fetchHolidaysSafe(start, end);
        int count = 0;
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            if (isWeeklyOff(employee, d, policy) || isHoliday(employee, d, holidays)) {
                continue;
            }
            count++;
        }
        return count;
    }

    public double calculateAvailableWorkingHours(Employee employee, LocalDate start, LocalDate end) {
        if (start == null || end == null || end.isBefore(start)) {
            return 0.0;
        }
        AttendancePolicy policy = getActivePolicyOrNull();
        double dailyHours = resolveDailyShiftHours(policy);
        List<Holiday> holidays = fetchHolidaysSafe(start, end);
        List<Leave> leaves = fetchApprovedLeavesSafe(employee, start, end);
        Map<LocalDate, Double> leaveFactorByDate = buildLeaveFactorByDate(leaves, start, end);

        double hours = 0.0;
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            if (isWeeklyOff(employee, d, policy) || isHoliday(employee, d, holidays)) {
                continue;
            }
            double leaveFactor = leaveFactorByDate.getOrDefault(d, 0.0);
            hours += dailyHours * Math.max(0.0, 1.0 - leaveFactor);
        }
        return round2(hours);
    }

    @Transactional(readOnly = true)
    public LeaveOverlapCheckResponse checkEmployeeLeaveOverlap(
            Long employeeId, LocalDate startDate, LocalDate endDate, String viewerEmail) {
        if (scope != null && viewerEmail != null) {
            scope.currentUser(viewerEmail);
        }
        if (employeeId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "employeeId is required");
        }
        Employee emp = employeeRepo.findById(employeeId)
                .filter(e -> !Boolean.TRUE.equals(e.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found: " + employeeId));

        LocalDate start = startDate != null ? startDate : (endDate != null ? endDate : LocalDate.now());
        LocalDate end = endDate != null ? endDate : start;
        if (end.isBefore(start)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "End date cannot be before start date");
        }

        return evaluateLeaveOverlap(emp, start, end, null);
    }

    public LeaveOverlapCheckResponse evaluateLeaveOverlap(
            Employee emp, LocalDate start, LocalDate end, Double overridePlannedHours) {
        AttendancePolicy policy = getActivePolicyOrNull();
        double dailyHours = resolveDailyShiftHours(policy);
        // Fetch holidays and leaves across a wide enough horizon to compute suggested extension cleanly
        LocalDate horizonEnd = end.plusDays(90);
        List<Holiday> holidays = fetchHolidaysSafe(start, horizonEnd);
        List<Leave> leaves = fetchApprovedLeavesSafe(emp, start, horizonEnd);
        Map<LocalDate, Double> leaveFactorByDate = buildLeaveFactorByDate(leaves, start, horizonEnd);

        int calendarDays = 0;
        int scheduledWorkingDays = 0;
        int weekendDays = 0;
        int holidayDays = 0;
        double overlapLeaveDays = 0.0;

        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            calendarDays++;
            if (isWeeklyOff(emp, d, policy)) {
                weekendDays++;
                continue;
            }
            if (isHoliday(emp, d, holidays)) {
                holidayDays++;
                continue;
            }
            scheduledWorkingDays++;
            double lf = leaveFactorByDate.getOrDefault(d, 0.0);
            overlapLeaveDays += lf;
        }

        overlapLeaveDays = round2(overlapLeaveDays);
        double plannedHours = overridePlannedHours != null && overridePlannedHours > 0
                ? round2(overridePlannedHours)
                : round2(scheduledWorkingDays * dailyHours);
        double overlapHours = round2(overlapLeaveDays * dailyHours);
        double availableHours = round2(Math.max(0.0, plannedHours - overlapHours));
        int availableWorkingDays = (int) Math.max(0, Math.round(scheduledWorkingDays - Math.floor(overlapLeaveDays)));

        LocalDate suggested = overlapLeaveDays > 0.0
                ? calculateSuggestedDeadlineFromLoaded(emp, start, plannedHours, dailyHours, policy, holidays, leaveFactorByDate, end)
                : end;

        LeaveOverlapCheckResponse res = new LeaveOverlapCheckResponse();
        res.setEmployeeId(emp.getId());
        res.setEmployeeName(emp.getFullName());
        res.setOriginalStartDate(start);
        res.setOriginalEndDate(end);
        res.setTotalCalendarDays(calendarDays);
        res.setTotalScheduledWorkingDays(scheduledWorkingDays);
        res.setWeekendDays(weekendDays);
        res.setHolidayDays(holidayDays);
        res.setApprovedLeaveDays(overlapLeaveDays);
        res.setAvailableWorkingDays(availableWorkingDays);
        res.setPlannedWorkingHours(plannedHours);
        res.setLeaveOverlapHours(overlapHours);
        res.setAvailableWorkingHours(availableHours);
        res.setHasOverlap(overlapLeaveDays > 0.0);
        res.setAutoExtensionEnabled(autoExtensionEnabled);
        res.setSuggestedDeadline(suggested);
        res.setSuggestedDueDateTime(suggested.atTime(LocalTime.of(18, 0)));
        res.setShiftName(resolveShiftName(policy));
        res.setShiftDurationHours(dailyHours);

        // Build per-leave breakdown segments within [start, end]
        List<LeaveOverlapCheckResponse.LeaveSegment> segments = new ArrayList<>();
        for (Leave leave : leaves) {
            if (leave.getStartDate() == null || leave.getEndDate() == null) continue;
            if (leave.getStartDate().isAfter(end) || leave.getEndDate().isBefore(start)) continue;
            LocalDate segStart = leave.getStartDate().isBefore(start) ? start : leave.getStartDate();
            LocalDate segEnd = leave.getEndDate().isAfter(end) ? end : leave.getEndDate();
            double segDays = 0.0;
            for (LocalDate d = segStart; !d.isAfter(segEnd); d = d.plusDays(1)) {
                if (isWeeklyOff(emp, d, policy) || isHoliday(emp, d, holidays)) continue;
                segDays += isHalfDay(leave) ? 0.5 : 1.0;
            }
            if (segDays > 0) {
                LeaveOverlapCheckResponse.LeaveSegment seg = new LeaveOverlapCheckResponse.LeaveSegment();
                seg.setLeaveId(leave.getId());
                seg.setLeaveType(leave.getLeaveType() != null ? leave.getLeaveType().getName() : "Approved Leave");
                seg.setStartDate(segStart);
                seg.setEndDate(segEnd);
                seg.setHalfDay(isHalfDay(leave));
                seg.setHalfDaySession(leave.getHalfDaySession() != null ? leave.getHalfDaySession().name() : null);
                seg.setOverlappingWorkingDays(round2(segDays));
                seg.setOverlappingHours(round2(segDays * dailyHours));
                segments.add(seg);
            }
        }
        res.setLeaveSegments(segments);

        if (res.isHasOverlap()) {
            String leaveLabel = formatDays(overlapLeaveDays);
            res.setSummaryMessage(String.format(
                    "This employee has %s approved leave during the selected task period. Extend the deadline by %s working day(s) to %s to maintain the original %d-day working duration.",
                    leaveLabel, leaveLabel, suggested.format(DATE_FMT), scheduledWorkingDays));
        }
        return res;
    }

    public LocalDate calculateSuggestedDeadline(Employee emp, LocalDate originalStart, LocalDate originalEnd, Double plannedHours) {
        if (emp == null || originalStart == null || originalEnd == null) {
            return originalEnd;
        }
        return evaluateLeaveOverlap(emp, originalStart, originalEnd, plannedHours).getSuggestedDeadline();
    }

    private LocalDate calculateSuggestedDeadlineFromLoaded(
            Employee emp,
            LocalDate start,
            double plannedHours,
            double dailyHours,
            AttendancePolicy policy,
            List<Holiday> holidays,
            Map<LocalDate, Double> leaveFactorByDate,
            LocalDate minimumDate) {
        if (plannedHours <= 0) {
            return minimumDate;
        }
        double accumulated = 0.0;
        LocalDate cursor = start;
        LocalDate lastWorkingDate = start;
        for (int guard = 0; guard < 365; guard++) {
            boolean nonWorking = isWeeklyOff(emp, cursor, policy) || isHoliday(emp, cursor, holidays);
            if (!nonWorking) {
                double leaveFactor = leaveFactorByDate.getOrDefault(cursor, 0.0);
                double capacity = dailyHours * Math.max(0.0, 1.0 - leaveFactor);
                if (capacity > 0.001) {
                    accumulated += capacity;
                    lastWorkingDate = cursor;
                    if (accumulated + 0.001 >= plannedHours) {
                        return lastWorkingDate.isBefore(minimumDate) ? minimumDate : lastWorkingDate;
                    }
                }
            }
            cursor = cursor.plusDays(1);
        }
        return minimumDate;
    }

    /**
     * Triggered when a leave request receives final APPROVED status.
     * Idempotent: never creates or applies duplicate extensions for the same (task, employee, leave).
     */
    @Transactional
    public List<TaskDeadlineExtensionDto> handleLeaveApprovedEvent(Leave approvedLeave) {
        if (approvedLeave == null
                || Boolean.TRUE.equals(approvedLeave.getIsDeleted())
                || approvedLeave.getStatus() != LeaveStatus.APPROVED
                || approvedLeave.getEmployee() == null
                || approvedLeave.getEmployee().getId() == null
                || approvedLeave.getStartDate() == null
                || approvedLeave.getEndDate() == null) {
            return List.of();
        }

        Employee emp = approvedLeave.getEmployee();
        List<Task> activeTasks = taskRepo.findActiveByAssignedToIdIn(List.of(emp.getId()));
        if (assignmentRepo != null) {
            List<Long> sharedTaskIds = assignmentRepo.findActiveTaskIdsByAssigneeId(emp.getId());
            if (!sharedTaskIds.isEmpty()) {
                Set<Long> seen = new HashSet<>();
                activeTasks.forEach(t -> seen.add(t.getId()));
                List<Long> missing = sharedTaskIds.stream().filter(id -> !seen.contains(id)).toList();
                if (!missing.isEmpty()) {
                    List<Task> combined = new ArrayList<>(activeTasks);
                    combined.addAll(taskRepo.findAllWithAssociationsByIdIn(missing));
                    activeTasks = combined;
                }
            }
        }

        if (activeTasks.isEmpty()) {
            return List.of();
        }

        AttendancePolicy policy = getActivePolicyOrNull();
        double dailyHours = resolveDailyShiftHours(policy);
        LocalDateTime now = LocalDateTime.now();
        List<TaskDeadlineExtensionDto> created = new ArrayList<>();

        for (Task task : activeTasks) {
            if (task == null || Boolean.TRUE.equals(task.getIsDeleted()) || Boolean.TRUE.equals(task.getIsArchived())) {
                continue;
            }
            TaskStatus st = task.getStatus();
            if (st == null || st == TaskStatus.COMPLETED || st == TaskStatus.CANCELLED || st == TaskStatus.REJECTED) {
                continue;
            }

            LocalDateTime currentEffectiveDue = task.getEffectiveDueDate() != null ? task.getEffectiveDueDate() : task.getDueDate();
            if (currentEffectiveDue == null) {
                continue;
            }

            LocalDate taskStart = task.getStartDate() != null ? task.getStartDate().toLocalDate() : currentEffectiveDue.toLocalDate();
            LocalDate currentDueDate = currentEffectiveDue.toLocalDate();

            // Only process if leave overlaps the task's active schedule
            if (approvedLeave.getStartDate().isAfter(currentDueDate) || approvedLeave.getEndDate().isBefore(taskStart)) {
                continue;
            }

            // Idempotency guard: skip if this leave request was already processed for this task + employee
            if (extensionRepo != null && approvedLeave.getId() != null
                    && extensionRepo.existsByTask_IdAndEmployee_IdAndLeaveRequestIdAndApprovalStatusIn(
                    task.getId(), emp.getId(), approvedLeave.getId(), ACTIVE_EXTENSION_STATUSES)) {
                continue;
            }

            LocalDate origDue = task.getOriginalDueDate() != null ? task.getOriginalDueDate().toLocalDate() : currentDueDate;
            double plannedHours = task.getPlannedWorkingHours() != null && task.getPlannedWorkingHours() > 0
                    ? task.getPlannedWorkingHours()
                    : round2(calculateWorkingDays(emp, taskStart, origDue) * dailyHours);
            if (task.getPlannedWorkingHours() == null || task.getPlannedWorkingHours() <= 0) {
                task.setPlannedWorkingHours(plannedHours);
            }
            if (task.getOriginalDueDate() == null) {
                task.setOriginalDueDate(currentEffectiveDue);
            }

            LeaveOverlapCheckResponse eval = evaluateLeaveOverlap(emp, taskStart, currentDueDate, plannedHours);
            if (!eval.isHasOverlap() || eval.getSuggestedDeadline() == null
                    || !eval.getSuggestedDeadline().isAfter(currentDueDate)) {
                continue;
            }

            // Compute actual incremental leave hours within this leave request intersecting task window
            LocalDate lStart = approvedLeave.getStartDate().isBefore(taskStart) ? taskStart : approvedLeave.getStartDate();
            LocalDate lEnd = approvedLeave.getEndDate().isAfter(currentDueDate) ? currentDueDate : approvedLeave.getEndDate();
            double leaveDays = 0.0;
            List<Holiday> hols = fetchHolidaysSafe(lStart, lEnd);
            for (LocalDate d = lStart; !d.isAfter(lEnd); d = d.plusDays(1)) {
                if (isWeeklyOff(emp, d, policy) || isHoliday(emp, d, hols)) continue;
                leaveDays += isHalfDay(approvedLeave) ? 0.5 : 1.0;
            }
            if (leaveDays <= 0.0) {
                continue;
            }
            double extHours = round2(leaveDays * dailyHours);

            LocalTime dueTime = currentEffectiveDue.toLocalTime();
            LocalDateTime revisedDue = LocalDateTime.of(eval.getSuggestedDeadline(), dueTime);

            TaskAssignment assignment = assignmentRepo != null
                    ? assignmentRepo.findFirstByTask_IdAndAssignee_IdAndIsActiveTrueOrderByIsPrimaryDescIdAsc(task.getId(), emp.getId()).orElse(null)
                    : null;

            TaskDeadlineExtension ext = new TaskDeadlineExtension();
            ext.setTask(task);
            ext.setAssignmentId(assignment != null ? assignment.getId() : null);
            ext.setEmployee(emp);
            ext.setLeaveRequestId(approvedLeave.getId());
            ext.setPreviousDueDate(currentEffectiveDue);
            ext.setRevisedDueDate(revisedDue);
            ext.setExtensionHours(extHours);
            ext.setExtensionDays(leaveDays);
            ext.setExtensionType("POST_APPROVAL_LEAVE");
            ext.setReason("Approved leave (" + formatDays(leaveDays) + " from " + lStart + " to " + lEnd + ")");
            ext.setCreatedAt(now);
            ext.setUpdatedAt(now);

            Employee manager = resolveTaskOwnerManager(task, emp);
            if (autoExtensionEnabled) {
                ext.setApprovalStatus("AUTO_APPLIED");
                ext.setApprovedBy(manager);
                ext.setApprovedAt(now);
                TaskDeadlineExtension savedExt = extensionRepo != null ? extensionRepo.save(ext) : ext;
                applyExtensionToTaskAndAssignment(task, assignment, revisedDue, extHours, ext.getReason(), manager, now);
                if (notificationService != null && manager != null) {
                    notificationService.notify(task, manager, emp, "LEAVE_AUTO_EXTENDED",
                            "Task Deadline Auto-Extended",
                            emp.getFullName() + "'s leave (" + formatDays(leaveDays)
                                    + ") automatically extended \"" + task.getTitle() + "\" deadline to "
                                    + revisedDue.toLocalDate().format(DATE_FMT));
                }
                if (notificationService != null) {
                    notificationService.notify(task, emp, manager != null ? manager : emp, "DEADLINE_EXTENDED",
                            "Task Deadline Extended",
                            "Your approved leave extended \"" + task.getTitle() + "\" deadline to "
                                    + revisedDue.toLocalDate().format(DATE_FMT));
                }
                created.add(toDto(savedExt));
            } else {
                ext.setApprovalStatus("PENDING");
                TaskDeadlineExtension savedExt = extensionRepo != null ? extensionRepo.save(ext) : ext;
                taskRepo.save(task);
                if (notificationService != null && manager != null) {
                    notificationService.notify(task, manager, emp, "LEAVE_EXTENSION_PENDING",
                            "Leave Deadline Extension Suggested",
                            emp.getFullName() + " has approved leave (" + formatDays(leaveDays)
                                    + ") overlapping \"" + task.getTitle() + "\". Suggested deadline: "
                                    + revisedDue.toLocalDate().format(DATE_FMT));
                }
                created.add(toDto(savedExt));
            }
        }
        return created;
    }

    /**
     * When an approved leave is cancelled/withdrawn, close PENDING recommendations without automatically
     * shortening any already confirmed/applied deadline (requires authorized decision).
     */
    @Transactional
    public void handleLeaveCancelledOrModified(Leave leave) {
        if (leave == null || leave.getId() == null || extensionRepo == null) return;
        LocalDateTime now = LocalDateTime.now();
        List<TaskDeadlineExtension> pending = extensionRepo.findByLeaveRequestIdAndApprovalStatusIn(
                leave.getId(), List.of("PENDING"));
        for (TaskDeadlineExtension ext : pending) {
            ext.setApprovalStatus("CANCELLED");
            ext.setReason((ext.getReason() != null ? ext.getReason() + " — " : "") + "Leave cancelled/modified");
            ext.setUpdatedAt(now);
            extensionRepo.save(ext);
        }
    }

    @Transactional
    public TaskDeadlineExtensionDto applyPendingExtension(Long extId, String customReason, String actorEmail) {
        return applyPendingExtension(extId, customReason, null, actorEmail);
    }

    @Transactional
    public TaskDeadlineExtensionDto applyPendingExtension(
            Long extId, String customReason, String customRevisedDueDate, String actorEmail) {
        if (extensionRepo == null) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Extension repository unavailable");
        }
        Employee actor = scope.currentUser(actorEmail);
        scope.assertCanWriteTasks(actor);

        TaskDeadlineExtension ext = extensionRepo.findById(extId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Extension request not found"));
        Task task = ext.getTask();
        if (!scope.canReviewTask(actor, task) && scope.roleOf(actor) != RoleType.ADMIN) {
            throw scope.forbidden("You are not authorized to apply this deadline extension");
        }
        if ("APPLIED".equals(ext.getApprovalStatus()) || "AUTO_APPLIED".equals(ext.getApprovalStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This leave deadline extension has already been applied");
        }
        if (!"PENDING".equals(ext.getApprovalStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Extension request is " + ext.getApprovalStatus());
        }

        LocalDateTime targetRevisedDue = ext.getRevisedDueDate();
        if (StringUtils.hasText(customRevisedDueDate)) {
            String raw = customRevisedDueDate.trim();
            LocalTime defaultTime = targetRevisedDue != null ? targetRevisedDue.toLocalTime() : LocalTime.of(23, 59);
            try {
                if (raw.length() == 10) {
                    targetRevisedDue = LocalDate.parse(raw).atTime(defaultTime);
                } else {
                    targetRevisedDue = LocalDateTime.parse(raw);
                }
            } catch (Exception ex) {
                throw scope.badRequest("Invalid extended due date format. Expected YYYY-MM-DD.");
            }
            if (ext.getPreviousDueDate() != null
                    && targetRevisedDue.toLocalDate().isBefore(ext.getPreviousDueDate().toLocalDate())) {
                throw scope.badRequest("Extended due date cannot be earlier than the previous due date");
            }
        }

        LocalDateTime now = LocalDateTime.now();
        String reason = StringUtils.hasText(customReason) ? customReason.trim() : ext.getReason();
        ext.setRevisedDueDate(targetRevisedDue);
        ext.setApprovalStatus("APPLIED");
        ext.setApprovedBy(actor);
        ext.setApprovedAt(now);
        ext.setReason(reason);
        ext.setUpdatedAt(now);
        TaskDeadlineExtension saved = extensionRepo.save(ext);

        TaskAssignment assignment = (assignmentRepo != null && ext.getEmployee() != null)
                ? assignmentRepo.findFirstByTask_IdAndAssignee_IdAndIsActiveTrueOrderByIsPrimaryDescIdAsc(
                task.getId(), ext.getEmployee().getId()).orElse(null)
                : null;
        applyExtensionToTaskAndAssignment(task, assignment, targetRevisedDue,
                ext.getExtensionHours() != null ? ext.getExtensionHours() : 0.0, reason, actor, now);

        if (notificationService != null && ext.getEmployee() != null) {
            notificationService.notify(task, ext.getEmployee(), actor, "DEADLINE_EXTENDED",
                    "Task Deadline Extended",
                    actor.getFullName() + " extended deadline of \"" + task.getTitle() + "\" to "
                            + targetRevisedDue.toLocalDate().format(DATE_FMT));
        }
        return toDto(saved);
    }

    @Transactional
    public TaskDeadlineExtensionDto dismissPendingExtension(Long extId, String reason, String actorEmail) {
        if (extensionRepo == null) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Extension repository unavailable");
        }
        Employee actor = scope.currentUser(actorEmail);
        scope.assertCanWriteTasks(actor);
        if (!StringUtils.hasText(reason)) {
            throw scope.badRequest("A reason is required to keep the original deadline");
        }

        TaskDeadlineExtension ext = extensionRepo.findById(extId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Extension request not found"));
        Task task = ext.getTask();
        if (!scope.canReviewTask(actor, task) && scope.roleOf(actor) != RoleType.ADMIN) {
            throw scope.forbidden("You are not authorized to dismiss this deadline extension");
        }
        if (!"PENDING".equals(ext.getApprovalStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Extension request is already " + ext.getApprovalStatus());
        }

        LocalDateTime now = LocalDateTime.now();
        ext.setApprovalStatus("DECLINED");
        ext.setReason(reason.trim());
        ext.setApprovedBy(actor);
        ext.setApprovedAt(now);
        ext.setUpdatedAt(now);
        TaskDeadlineExtension saved = extensionRepo.save(ext);

        if (activityService != null) {
            activityService.log(task, actor, "DEADLINE_EXTENSION_DECLINED", "dueDate",
                    ext.getPreviousDueDate() != null ? ext.getPreviousDueDate().toString() : null,
                    ext.getRevisedDueDate().toString(),
                    "Kept original deadline: " + reason.trim());
        }
        return toDto(saved);
    }

    /** Records an assignment-time extension decision (applied or kept original with mandatory reason). */
    @Transactional
    public void recordAssignmentExtensionDecision(
            Task task,
            Employee assignee,
            LocalDateTime requestedDueDate,
            LocalDateTime appliedDueDate,
            double plannedHours,
            double leaveHours,
            double leaveDays,
            boolean applied,
            String reason,
            Employee actor) {
        if (task == null || assignee == null) return;
        LocalDateTime now = LocalDateTime.now();
        task.setOriginalDueDate(requestedDueDate);
        task.setEffectiveDueDate(appliedDueDate);
        task.setDueDate(appliedDueDate);
        task.setPlannedWorkingHours(plannedHours);
        if (applied) {
            task.setLeaveExtensionHours(leaveHours);
            task.setExtensionReason(reason);
            task.setExtendedBy(actor);
            task.setExtendedAt(now);
        }
        taskRepo.save(task);

        if (assignmentRepo != null) {
            assignmentRepo.findFirstByTask_IdAndAssignee_IdAndIsActiveTrueOrderByIsPrimaryDescIdAsc(
                    task.getId(), assignee.getId()).ifPresent(ta -> {
                ta.setOriginalDueDate(requestedDueDate);
                ta.setEffectiveDueDate(appliedDueDate);
                ta.setPlannedWorkingHours(plannedHours);
                if (applied) {
                    ta.setLeaveExtensionHours(leaveHours);
                    ta.setExtensionReason(reason);
                    ta.setExtendedAt(now);
                }
                assignmentRepo.save(ta);
            });
        }

        if (extensionRepo != null) {
            TaskDeadlineExtension ext = new TaskDeadlineExtension();
            ext.setTask(task);
            ext.setEmployee(assignee);
            ext.setPreviousDueDate(requestedDueDate);
            ext.setRevisedDueDate(appliedDueDate);
            ext.setExtensionHours(applied ? leaveHours : 0.0);
            ext.setExtensionDays(leaveDays);
            ext.setExtensionType("ASSIGNMENT_CONFLICT");
            ext.setApprovalStatus(applied ? "APPLIED" : "DECLINED");
            ext.setReason(reason);
            ext.setApprovedBy(actor);
            ext.setApprovedAt(now);
            ext.setCreatedAt(now);
            ext.setUpdatedAt(now);
            extensionRepo.save(ext);
        }
        if (activityService != null) {
            activityService.log(task, actor,
                    applied ? "DEADLINE_EXTENDED" : "DEADLINE_EXTENSION_DECLINED",
                    "dueDate",
                    requestedDueDate != null ? requestedDueDate.toString() : null,
                    appliedDueDate != null ? appliedDueDate.toString() : null,
                    applied ? ("Applied leave deadline extension: " + reason)
                            : ("Kept original deadline during leave conflict: " + reason));
        }
    }

    @Transactional(readOnly = true)
    public List<TaskDeadlineExtensionDto> getExtensionHistory(Long taskId, String actorEmail) {
        Employee viewer = scope.currentUser(actorEmail);
        Task task = taskRepo.findActiveById(taskId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found"));
        scope.assertCanViewTask(viewer, task);
        if (extensionRepo == null) return List.of();
        return extensionRepo.findByTask_IdOrderByCreatedAtDesc(taskId).stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TaskDeadlineExtensionDto> getPendingExtensions(String actorEmail) {
        Employee viewer = scope.currentUser(actorEmail);
        RoleType role = scope.roleOf(viewer);
        if (extensionRepo == null || role == RoleType.EMPLOYEE) {
            return List.of();
        }
        List<TaskDeadlineExtension> list = (role == RoleType.ADMIN || role == RoleType.HR)
                ? extensionRepo.findAllPendingWithDetails()
                : extensionRepo.findPendingForManager(viewer.getId());
        return list.stream().map(this::toDto).toList();
    }

    private void applyExtensionToTaskAndAssignment(
            Task task,
            TaskAssignment assignment,
            LocalDateTime revisedDue,
            double incrementalHours,
            String reason,
            Employee actor,
            LocalDateTime now) {
        LocalDateTime oldDue = task.getEffectiveDueDate() != null ? task.getEffectiveDueDate() : task.getDueDate();
        if (task.getOriginalDueDate() == null) {
            task.setOriginalDueDate(oldDue);
        }
        if (oldDue == null || revisedDue.isAfter(oldDue)) {
            task.setEffectiveDueDate(revisedDue);
            task.setDueDate(revisedDue);
        }
        double prevHours = task.getLeaveExtensionHours() != null ? task.getLeaveExtensionHours() : 0.0;
        task.setLeaveExtensionHours(round2(prevHours + incrementalHours));
        task.setExtensionReason(reason);
        task.setExtendedBy(actor);
        task.setExtendedAt(now);
        task.setUpdatedAt(now);
        Task savedTask = taskRepo.save(task);

        if (assignment != null) {
            if (assignment.getOriginalDueDate() == null) {
                assignment.setOriginalDueDate(oldDue);
            }
            if (assignment.getEffectiveDueDate() == null || revisedDue.isAfter(assignment.getEffectiveDueDate())) {
                assignment.setEffectiveDueDate(revisedDue);
            }
            double aPrev = assignment.getLeaveExtensionHours() != null ? assignment.getLeaveExtensionHours() : 0.0;
            assignment.setLeaveExtensionHours(round2(aPrev + incrementalHours));
            assignment.setExtensionReason(reason);
            assignment.setExtendedAt(now);
            assignment.setUpdatedAt(now);
            assignmentRepo.save(assignment);
        }

        // If subtask deadline now exceeds parent task deadline, recalculate parent effective deadline & notify parent owner
        if (savedTask.getParentTask() != null) {
            Task parent = savedTask.getParentTask();
            LocalDateTime parentDue = parent.getEffectiveDueDate() != null ? parent.getEffectiveDueDate() : parent.getDueDate();
            if (parentDue != null && revisedDue.isAfter(parentDue)) {
                if (parent.getOriginalDueDate() == null) {
                    parent.setOriginalDueDate(parentDue);
                }
                parent.setEffectiveDueDate(revisedDue);
                parent.setDueDate(revisedDue);
                parent.setExtensionReason("Adjusted from subtask leave extension (" + savedTask.getTitle() + ")");
                parent.setExtendedBy(actor);
                parent.setExtendedAt(now);
                parent.setUpdatedAt(now);
                taskRepo.save(parent);
                if (notificationService != null && parent.getAssignedBy() != null) {
                    notificationService.notify(parent, parent.getAssignedBy(), actor != null ? actor : savedTask.getAssignedTo(),
                            "PARENT_DEADLINE_ADJUSTED",
                            "Parent Task Deadline Adjusted",
                            "Subtask \"" + savedTask.getTitle() + "\" extended parent \"" + parent.getTitle()
                                    + "\" deadline to " + revisedDue.toLocalDate().format(DATE_FMT));
                }
            }
        }

        if (activityService != null && actor != null) {
            activityService.log(savedTask, actor, "DEADLINE_EXTENDED", "dueDate",
                    oldDue != null ? oldDue.toString() : null,
                    revisedDue.toString(),
                    "Extended deadline by " + incrementalHours + "h due to leave: " + reason);
        }
        if (performanceService != null) {
            performanceService.recalculateForTask(savedTask);
        }
    }

    private Employee resolveTaskOwnerManager(Task task, Employee emp) {
        if (task.getAssignedBy() != null && scope != null && scope.roleOf(task.getAssignedBy()) == RoleType.MANAGER) {
            return task.getAssignedBy();
        }
        if (emp.getManager() != null) {
            return emp.getManager();
        }
        return task.getAssignedBy();
    }

    private AttendancePolicy getActivePolicyOrNull() {
        return attendancePolicyRepo != null
                ? attendancePolicyRepo.findFirstByIsActiveTrueOrderByIdDesc().orElse(null)
                : null;
    }

    private List<Holiday> fetchHolidaysSafe(LocalDate start, LocalDate end) {
        if (calendarSupport == null) return List.of();
        List<Holiday> h = calendarSupport.fetchActiveHolidays(start, end);
        return h != null ? h : List.of();
    }

    private List<Leave> fetchApprovedLeavesSafe(Employee emp, LocalDate start, LocalDate end) {
        if (calendarSupport != null) {
            List<Leave> l = calendarSupport.getApprovedLeaves(emp, start, end);
            if (l != null) return l;
        }
        if (leaveRepo != null && emp != null) {
            return leaveRepo.findByEmployeeAndStartDateLessThanEqualAndEndDateGreaterThanEqual(emp, end, start).stream()
                    .filter(l -> l != null && !Boolean.TRUE.equals(l.getIsDeleted()) && l.getStatus() == LeaveStatus.APPROVED)
                    .toList();
        }
        return List.of();
    }

    private Map<LocalDate, Double> buildLeaveFactorByDate(List<Leave> leaves, LocalDate start, LocalDate end) {
        Map<LocalDate, Double> map = new HashMap<>();
        if (leaves == null) return map;
        for (Leave l : leaves) {
            if (l.getStartDate() == null || l.getEndDate() == null) continue;
            LocalDate ls = l.getStartDate().isBefore(start) ? start : l.getStartDate();
            LocalDate le = l.getEndDate().isAfter(end) ? end : l.getEndDate();
            double factor = isHalfDay(l) ? 0.5 : 1.0;
            for (LocalDate d = ls; !d.isAfter(le); d = d.plusDays(1)) {
                map.merge(d, factor, (oldV, newV) -> Math.min(1.0, oldV + newV));
            }
        }
        return map;
    }

    private boolean isHalfDay(Leave l) {
        if (calendarSupport != null) {
            return calendarSupport.isHalfDayLeave(l);
        }
        return Boolean.TRUE.equals(l.getIsHalfDay());
    }

    private boolean isWeeklyOff(Employee emp, LocalDate d, AttendancePolicy policy) {
        if (calendarSupport != null) {
            return calendarSupport.isWeeklyOff(d, policy, emp);
        }
        return d.getDayOfWeek().getValue() >= 6;
    }

    private boolean isHoliday(Employee emp, LocalDate d, List<Holiday> holidays) {
        return calendarSupport != null && calendarSupport.isHolidayForEmployee(emp, d, holidays);
    }

    private TaskDeadlineExtensionDto toDto(TaskDeadlineExtension ext) {
        TaskDeadlineExtensionDto dto = new TaskDeadlineExtensionDto();
        dto.setId(ext.getId());
        if (ext.getTask() != null) {
            dto.setTaskId(ext.getTask().getId());
            dto.setTaskCode(ext.getTask().getTaskCode());
            dto.setTaskTitle(ext.getTask().getTitle());
        }
        dto.setAssignmentId(ext.getAssignmentId());
        if (ext.getEmployee() != null) {
            dto.setEmployeeId(ext.getEmployee().getId());
            dto.setEmployeeName(ext.getEmployee().getFullName());
        }
        dto.setLeaveRequestId(ext.getLeaveRequestId());
        dto.setPreviousDueDate(ext.getPreviousDueDate());
        dto.setRevisedDueDate(ext.getRevisedDueDate());
        dto.setExtensionHours(ext.getExtensionHours());
        dto.setExtensionDays(ext.getExtensionDays());
        dto.setExtensionType(ext.getExtensionType());
        dto.setApprovalStatus(ext.getApprovalStatus());
        dto.setReason(ext.getReason());
        if (ext.getApprovedBy() != null) {
            dto.setApprovedById(ext.getApprovedBy().getId());
            dto.setApprovedByName(ext.getApprovedBy().getFullName());
        }
        dto.setApprovedAt(ext.getApprovedAt());
        dto.setCreatedAt(ext.getCreatedAt());
        return dto;
    }

    private static String formatDays(double days) {
        if (days == Math.floor(days)) {
            return String.valueOf((long) days);
        }
        return String.format(Locale.ROOT, "%.1f", days);
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
