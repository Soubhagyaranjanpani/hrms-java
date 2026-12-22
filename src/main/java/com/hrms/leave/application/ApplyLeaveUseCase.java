package com.hrms.leave.application;

import com.hrms.audit.application.AuditLogService;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.LeaveApprovalConfig;
import com.hrms.leave.domain.LeaveBalance;
import com.hrms.leave.domain.LeavePolicy;
import com.hrms.leave.domain.LeaveType;
import com.hrms.leave.domain.enums.ApprovalRoleType;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.dto.LeaveApplyRequest;
import com.hrms.leave.engine.ApproverResolver;
import com.hrms.leave.engine.LeavePolicyEngine;
import com.hrms.leave.infrastructure.LeaveApprovalConfigRepository;
import com.hrms.leave.infrastructure.LeaveBalanceRepository;
import com.hrms.leave.infrastructure.LeavePolicyRepository;
import com.hrms.leave.infrastructure.LeaveRepository;
import com.hrms.leave.infrastructure.LeaveTypeRepository;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ApplyLeaveUseCase {

    private final EmployeeRepository employeeRepo;
    private final LeaveTypeRepository leaveTypeRepo;
    private final LeaveRepository leaveRepo;
    private final LeaveBalanceRepository balanceRepo;
    private final LeavePolicyRepository policyRepo;
    private final LeaveApprovalConfigRepository configRepo;
    private final ApproverResolver approverResolver;
    private final AuditLogService auditLogService;
    private final LeavePolicyEngine policyEngine;
    private final LeaveScopeHelper scopeHelper;

    @Transactional
    public String execute(LeaveApplyRequest request, Principal principal) {
        if (principal == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "Please log in to apply for leave");
        }

        Employee employee = employeeRepo.findByEmail(principal.getName())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Employee not found"));

        if (request == null || request.getLeaveTypeId() == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Leave type is required");
        }

        LocalDate startDate = request.getStartDate();
        LocalDate endDate = request.getEndDate();

        if (startDate == null || endDate == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Start date and end date are required");
        }

        if (endDate.isBefore(startDate)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "End date cannot be before start date");
        }

        int balanceYear = startDate.getYear();
        if (balanceYear != endDate.getYear()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Submit separate leave requests for dates in different years");
        }

        LocalDate joiningDate = employee.getJoiningDate();
        if (joiningDate == null) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Your joining date is missing. Contact HR to update it");
        }

        if (startDate.isBefore(joiningDate)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Leave must start on or after your recorded joining date");
        }

        LeaveType leaveType = leaveTypeRepo.findById(request.getLeaveTypeId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Leave type not found"));

        if (!Boolean.TRUE.equals(leaveType.getIsActive())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "The selected leave type is inactive");
        }

        LeavePolicy policy = policyRepo.findByLeaveTypeAndIsActiveTrue(leaveType)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "No active policy is configured for the selected leave type"));

        policyEngine.validate(request, employee, policy);

        if (leaveRepo.existsByEmployeeAndDateRange(
                employee.getId(), startDate, endDate)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Leave already exists for the selected dates");
        }

        double days = policyEngine.calculateLeaveDays(request, employee, policy);
        if (days <= 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "The selected dates do not contain any chargeable leave days");
        }

        LeaveBalance balance = balanceRepo
                .findByEmployeeAndLeaveTypeAndYear(employee, leaveType, balanceYear)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "No leave balance is configured for " + balanceYear));

        if (balance.getRemaining() == null) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Your leave balance is incomplete. Contact HR");
        }

        if (balance.getRemaining() < days) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Insufficient leave balance");
        }

        boolean halfDay = Boolean.TRUE.equals(request.getIsHalfDay());

        Leave leave = new Leave();
        leave.setEmployee(employee);
        leave.setLeaveType(leaveType);
        leave.setStartDate(startDate);
        leave.setEndDate(endDate);
        leave.setIsHalfDay(halfDay);
        leave.setHalfDaySession(halfDay ? request.getHalfDaySession() : null);
        leave.setTotalDays(days);
        leave.setReason(request.getReason());
        leave.setCreatedAt(LocalDateTime.now());
        leave.setIsDeleted(false);

        ApprovalRoleType level1Role = scopeHelper.isManager(employee)
                ? ApprovalRoleType.HR
                : ApprovalRoleType.MANAGER;

        List<LeaveApprovalConfig> configs =
                configRepo.findByLeaveTypeAndIsActiveTrueOrderByLevelAsc(leaveType);
        LeaveApprovalConfig level1Config = configs.stream()
                .filter(c -> c != null && Integer.valueOf(1).equals(c.getLevel())
                        && c.getRoleType() == level1Role)
                .findFirst()
                .orElseGet(() -> defaultLevel1Config(leaveType, level1Role));

        Employee firstApprover = approverResolver.resolveNextApprover(leave, level1Config);
        if (firstApprover == null) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    level1Role == ApprovalRoleType.HR
                            ? "No HR reviewer is assigned to approve your leave request"
                            : "No reporting manager or Level 1 approver is assigned to your profile");
        }

        leave.setCurrentApprovalLevel(level1Config.getLevel());
        leave.setCurrentApprover(firstApprover);
        leave.setStatus(LeaveStatus.PENDING);

        Leave savedLeave = leaveRepo.save(leave);

        auditLogService.log(
                "LEAVE",
                savedLeave.getId(),
                "LEAVE_APPLIED",
                employee.getEmail(),
                null,
                savedLeave
        );

        return "Leave applied successfully";
    }

    private LeaveApprovalConfig defaultLevel1Config(LeaveType leaveType, ApprovalRoleType roleType) {
        LeaveApprovalConfig config = new LeaveApprovalConfig();
        config.setLeaveType(leaveType);
        config.setLevel(1);
        config.setRoleType(roleType);
        config.setIsActive(true);
        return config;
    }
}