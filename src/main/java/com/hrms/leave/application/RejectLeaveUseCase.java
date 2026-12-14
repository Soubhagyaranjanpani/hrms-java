package com.hrms.leave.application;

import com.hrms.audit.application.AuditLogService;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.LeaveApprovalHistory;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.dto.LeaveApprovalRequest;
import com.hrms.leave.infrastructure.LeaveApprovalHistoryRepository;
import com.hrms.leave.infrastructure.LeaveRepository;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class RejectLeaveUseCase {

    private final LeaveRepository leaveRepo;
    private final EmployeeRepository employeeRepo;
    private final LeaveApprovalHistoryRepository historyRepo;
    private final AuditLogService auditLogService;
    private final LeaveScopeHelper scopeHelper;

    @Transactional
    public String execute(LeaveApprovalRequest request, String approverEmail) {
        if (approverEmail == null || approverEmail.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Please log in to reject leave");
        }
        Employee approver = employeeRepo.findByEmail(approverEmail)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Approver not found"));

        if (scopeHelper.isAdmin(approver)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Admin access is read-only; Admins cannot reject leave requests");
        }

        if (request == null || request.getLeaveId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Leave ID is required");
        }
        if (request.getRemarks() == null || request.getRemarks().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Rejection reason is required");
        }

        Leave leave = leaveRepo.findByIdForUpdate(request.getLeaveId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Leave not found"));

        if (Boolean.TRUE.equals(leave.getIsDeleted())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Leave request was deleted");
        }

        if (leave.getEmployee() != null && scopeHelper.isSameEmployee(approver, leave.getEmployee())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "You cannot reject your own leave request");
        }

        LeaveStatus oldStatus = leave.getStatus();
        if (!(LeaveStatus.PENDING.equals(oldStatus) || LeaveStatus.PENDING_L2.equals(oldStatus))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Leave request has already been processed");
        }

        Employee effectiveApprover = leave.getCurrentApprover();
        if (effectiveApprover == null
                && LeaveStatus.PENDING.equals(oldStatus)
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
                    "You are not authorized to reject this leave request");
        }

        int currentLevel = leave.getCurrentApprovalLevel() != null ? leave.getCurrentApprovalLevel() : 1;
        String reason = request.getRemarks().trim();

        LeaveApprovalHistory history = new LeaveApprovalHistory();
        history.setLeave(leave);
        history.setApprover(approver);
        history.setLevel(currentLevel);
        history.setStatus(LeaveStatus.REJECTED);
        history.setRemarks(reason);
        history.setActionAt(LocalDateTime.now());
        historyRepo.save(history);

        leave.setStatus(LeaveStatus.REJECTED);
        leave.setRejectionReason(reason);
        leave.setCurrentApprover(null);

        leaveRepo.save(leave);
        auditLogService.log(
                "LEAVE",
                leave.getId(),
                "LEAVE_REJECTED_LEVEL_" + currentLevel,
                approverEmail,
                oldStatus,
                LeaveStatus.REJECTED
        );

        return "Leave rejected";
    }
}
