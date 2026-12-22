package com.hrms.leave.application;

import com.hrms.attendance.domain.Attendance;
import com.hrms.attendance.domain.AttendanceStatus;
import com.hrms.attendance.infrastructure.AttendanceRepository;
import com.hrms.audit.application.AuditLogService;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.LeaveApprovalConfig;
import com.hrms.leave.domain.LeaveApprovalHistory;
import com.hrms.leave.domain.LeaveBalance;
import com.hrms.leave.domain.LeavePolicy;
import com.hrms.leave.domain.LeaveType;
import com.hrms.leave.domain.enums.ApprovalRoleType;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.dto.LeaveApprovalRequest;
import com.hrms.leave.engine.ApproverResolver;
import com.hrms.leave.engine.LeavePolicyEngine;
import com.hrms.leave.infrastructure.LeaveApprovalConfigRepository;
import com.hrms.leave.infrastructure.LeaveApprovalHistoryRepository;
import com.hrms.leave.infrastructure.LeaveBalanceRepository;
import com.hrms.leave.infrastructure.LeavePolicyRepository;
import com.hrms.leave.infrastructure.LeaveRepository;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
public class ApproveLeaveUseCase {

    private final LeaveRepository leaveRepo;
    private final EmployeeRepository employeeRepo;
    private final LeavePolicyRepository policyRepo;
    private final LeaveApprovalHistoryRepository historyRepo;
    private final LeaveBalanceRepository balanceRepo;
    private final LeaveApprovalConfigRepository configRepo;
    private final AttendanceRepository attendanceRepo;
    private final ApproverResolver approverResolver;
    private final LeavePolicyEngine policyEngine;
    private final AuditLogService auditLogService;
    private final LeaveScopeHelper scopeHelper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.hrms.task.application.TaskDeadlineCalculationService taskDeadlineCalculationService;

    @Transactional
    public String execute(LeaveApprovalRequest request, Principal principal) {
        if (principal == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Please log in to approve leave");
        }
        Employee approver = employeeRepo.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Approver not found"));

        if (scopeHelper.isAdmin(approver)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Admin access is read-only; Admins cannot approve leave requests");
        }

        if (request == null || request.getLeaveId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Leave ID is required");
        }

        Leave leave = leaveRepo.findByIdForUpdate(request.getLeaveId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Leave not found"));

        if (Boolean.TRUE.equals(leave.getIsDeleted())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Leave request was deleted");
        }

        if (leave.getEmployee() != null && scopeHelper.isSameEmployee(approver, leave.getEmployee())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "You cannot approve your own leave request");
        }

        LeaveStatus oldStatus = leave.getStatus();

        if (!(LeaveStatus.PENDING.equals(leave.getStatus())
                || LeaveStatus.PENDING_L2.equals(leave.getStatus()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Leave request has already been processed");
        }

        Employee effectiveApprover = leave.getCurrentApprover();
        if (effectiveApprover == null
                && LeaveStatus.PENDING.equals(leave.getStatus())
                && leave.getEmployee() != null) {
            Employee reportingManager = leave.getEmployee().getManager();
            if (reportingManager != null
                    && !Boolean.TRUE.equals(reportingManager.getIsDeleted())
                    && !Boolean.FALSE.equals(reportingManager.getIsActive())) {
                effectiveApprover = reportingManager;
            }
        }

        if (effectiveApprover == null || effectiveApprover.getId() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This pending leave request has no assigned approver. Report it to HR/Admin for resolution");
        }

        if (!effectiveApprover.getId().equals(approver.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "You are not authorized to approve this leave request");
        }

        LeavePolicy activePolicy = policyRepo.findByLeaveTypeAndIsActiveTrue(leave.getLeaveType()).orElse(null);

        Employee applicant = leave.getEmployee();
        boolean isManagerApplicant = scopeHelper.isManager(applicant);
        boolean isHrApplicant = scopeHelper.isHr(applicant);

        List<LeaveApprovalConfig> configs;
        if (isManagerApplicant) {
            // Managers follow a 1-level approval workflow: HR only.
            configs = List.of(singleLevelConfig(leave.getLeaveType(), ApprovalRoleType.HR));
        } else if (isHrApplicant) {
            // HR follows a 1-level approval workflow: reporting Manager only.
            configs = List.of(singleLevelConfig(leave.getLeaveType(), ApprovalRoleType.MANAGER));
        } else {
            // Regular employees follow a 2-level workflow: Level 1 Manager -> Level 2 HR.
            configs = configRepo.findByLeaveTypeAndIsActiveTrueOrderByLevelAsc(leave.getLeaveType());
            boolean hasTwoStageManagerToHr = configs.size() >= 2
                    && configs.get(0).getRoleType() == ApprovalRoleType.MANAGER
                    && configs.get(1).getRoleType() == ApprovalRoleType.HR;
            if (!hasTwoStageManagerToHr) {
                configs = defaultApprovalConfigs(leave.getLeaveType(), activePolicy);
            }
        }

        int currentLevel = leave.getCurrentApprovalLevel() != null ? leave.getCurrentApprovalLevel() : 1;

        LeaveApprovalConfig currentConfig = configs.stream()
                .filter(c -> c.getLevel().equals(currentLevel))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Invalid approval level configuration"));

        boolean alreadyApproved = historyRepo.existsByLeaveAndApproverAndLevel(
                leave, approver, currentLevel);
        if (alreadyApproved) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Already approved at this level");
        }

        LeaveApprovalHistory history = new LeaveApprovalHistory();
        history.setLeave(leave);
        history.setApprover(approver);
        history.setLevel(currentLevel);
        history.setStatus(LeaveStatus.APPROVED);
        history.setRemarks(request.getRemarks());
        history.setActionAt(LocalDateTime.now());
        historyRepo.save(history);

        int nextLevel = currentLevel + 1;
        LeaveApprovalConfig nextConfig = configs.stream()
                .filter(c -> c.getLevel().equals(nextLevel))
                .findFirst()
                .orElse(null);

        // Safety guard: HR approval must never bounce back to HR or back to Level 1 Manager.
        if (nextConfig != null
                && nextConfig.getRoleType() == ApprovalRoleType.HR
                && scopeHelper.isHr(approver)) {
            nextConfig = null;
        }

        if (nextConfig != null) {
            Employee nextApprover = approverResolver.resolveNextApprover(leave, nextConfig);
            if (nextApprover == null) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Next approver not found for level " + nextLevel);
            }

            leave.setCurrentApprovalLevel(nextLevel);
            leave.setCurrentApprover(nextApprover);
            leave.setStatus(LeaveStatus.PENDING_L2);
        } else {
            leave.setStatus(LeaveStatus.APPROVED);
            leave.setCurrentApprover(null);

            LeaveBalance balance = balanceRepo.findForUpdate(
                    leave.getEmployee(),
                    leave.getLeaveType(),
                    leave.getStartDate().getYear()
            ).orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Leave balance not found"));

            double currentUsed = balance.getUsed() != null ? balance.getUsed() : 0.0;
            double currentRemaining = balance.getRemaining() != null ? balance.getRemaining() : 0.0;
            double daysToDeduct = leave.getTotalDays() != null ? leave.getTotalDays() : 0.0;

            if (currentRemaining < daysToDeduct) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Insufficient leave balance at approval time");
            }

            balance.setUsed(currentUsed + daysToDeduct);
            balance.setRemaining(currentRemaining - daysToDeduct);
            balanceRepo.save(balance);

            syncAttendanceOnApproval(leave, activePolicy, approver.getEmail());
        }

        leaveRepo.save(leave);

        if (LeaveStatus.APPROVED.equals(leave.getStatus()) && taskDeadlineCalculationService != null) {
            try {
                taskDeadlineCalculationService.handleLeaveApprovedEvent(leave);
            } catch (Exception ex) {
                // Leave approval remains authoritative even if task notification/extension hooks warn
                log.warn("Failed to process task deadline hook for approved leave id={}: {}",
                        leave.getId(), ex.getMessage(), ex);
            }
        }

        auditLogService.log(
                "LEAVE",
                leave.getId(),
                "LEAVE_APPROVED_LEVEL_" + currentLevel,
                principal.getName(),
                oldStatus,
                leave.getStatus()
        );

        return nextConfig != null
                ? "Leave approved at Level " + currentLevel + " and forwarded to HR"
                : "Leave approved successfully";
    }

    private void syncAttendanceOnApproval(Leave leave, LeavePolicy policy, String actorEmail) {
        Set<LocalDate> chargeableDates = policyEngine.resolveChargeableDates(leave, policy);
        boolean halfDay = Boolean.TRUE.equals(leave.getIsHalfDay());

        for (LocalDate date : chargeableDates) {
            Attendance att = attendanceRepo
                    .findByEmployeeAndDateForUpdate(leave.getEmployee(), date)
                    .orElse(null);

            if (att != null && !Boolean.TRUE.equals(att.getIsDeleted()) && att.getCheckIn() != null) {
                // Preserve existing punch records (checkIn, checkOut, workingHours, late/early flags).
                if (halfDay) {
                    att.setStatus(AttendanceStatus.HALF_DAY);
                    att.setUpdatedBy(actorEmail);
                    attendanceRepo.save(att);
                }
                continue;
            }

            Attendance target = att != null ? att : new Attendance();
            target.setEmployee(leave.getEmployee());
            target.setDate(date);
            target.setStatus(halfDay ? AttendanceStatus.HALF_DAY : AttendanceStatus.LEAVE);
            target.setIsManualEntry(true);
            target.setIsDeleted(false);
            if (target.getId() == null) {
                target.setCreatedBy(actorEmail);
            } else {
                target.setUpdatedBy(actorEmail);
            }
            attendanceRepo.save(target);
        }
    }

    private LeaveApprovalConfig singleLevelConfig(LeaveType leaveType, ApprovalRoleType roleType) {
        LeaveApprovalConfig level1 = new LeaveApprovalConfig();
        level1.setLeaveType(leaveType);
        level1.setLevel(1);
        level1.setRoleType(roleType);
        level1.setIsActive(true);
        return level1;
    }

    private List<LeaveApprovalConfig> defaultApprovalConfigs(LeaveType leaveType, LeavePolicy policy) {
        LeaveApprovalConfig level1 = new LeaveApprovalConfig();
        level1.setLeaveType(leaveType);
        level1.setLevel(1);
        level1.setRoleType(ApprovalRoleType.MANAGER);
        level1.setIsActive(true);

        LeaveApprovalConfig level2 = new LeaveApprovalConfig();
        level2.setLeaveType(leaveType);
        level2.setLevel(2);
        level2.setRoleType(ApprovalRoleType.HR);
        level2.setIsActive(true);
        return List.of(level1, level2);
    }
}