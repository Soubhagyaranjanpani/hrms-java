package com.hrms.leave.application;

import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.LeaveBalance;
import com.hrms.leave.domain.LeavePolicy;
import com.hrms.leave.domain.LeaveType;
import com.hrms.leave.domain.enums.HalfDaySession;
import com.hrms.leave.dto.LeaveApplyRequest;
import com.hrms.leave.dto.LeavePreviewRequest;
import com.hrms.leave.dto.LeavePreviewResponse;
import com.hrms.leave.engine.LeavePolicyEngine;
import com.hrms.leave.infrastructure.LeaveBalanceRepository;
import com.hrms.leave.infrastructure.LeavePolicyRepository;
import com.hrms.leave.infrastructure.LeaveRepository;
import com.hrms.leave.infrastructure.LeaveTypeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.time.LocalDate;
import java.time.Year;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class PreviewLeaveUseCase {

    private final EmployeeRepository employeeRepo;
    private final LeaveTypeRepository leaveTypeRepo;
    private final LeavePolicyRepository policyRepo;
    private final LeaveBalanceRepository balanceRepo;
    private final LeaveRepository leaveRepo;
    private final LeavePolicyEngine policyEngine;

    @Transactional(readOnly = true)
    public LeavePreviewResponse execute(LeavePreviewRequest request, Principal principal) {
        if (principal == null || principal.getName() == null || principal.getName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        Employee emp = employeeRepo.findByEmail(principal.getName())
                .filter(e -> !Boolean.TRUE.equals(e.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found"));

        int balanceYear = (request != null && request.getStartDate() != null)
                ? request.getStartDate().getYear()
                : Year.now().getValue();

        String managerName = emp.getManager() != null ? emp.getManager().getFullName() : null;
        List<String> validationErrors = new ArrayList<>();

        if (request == null || request.getLeaveTypeId() == null) {
            validationErrors.add("Leave type is required");
            return LeavePreviewResponse.builder()
                    .valid(false)
                    .balanceYear(balanceYear)
                    .joiningDate(emp.getJoiningDate())
                    .reportingManagerName(managerName)
                    .chargeableDays(0.0)
                    .validationErrors(validationErrors)
                    .build();
        }

        LeaveType leaveType = leaveTypeRepo.findById(request.getLeaveTypeId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Leave type not found"));

        LeavePolicy policy = policyRepo.findByLeaveTypeAndIsActiveTrue(leaveType).orElse(null);
        LeaveBalance balance = balanceRepo.findByEmployeeAndLeaveTypeAndYear(emp, leaveType, balanceYear).orElse(null);

        double annualEntitlement = leaveType.getMaxDaysPerYear() != null ? leaveType.getMaxDaysPerYear().doubleValue() : 0.0;
        double credited = balance != null && balance.getTotalAllocated() != null ? balance.getTotalAllocated() : 0.0;
        double carriedForward = balance != null && balance.getCarriedForward() != null ? balance.getCarriedForward() : 0.0;
        double used = balance != null && balance.getUsed() != null ? balance.getUsed() : 0.0;
        double available = balance != null && balance.getRemaining() != null ? balance.getRemaining() : 0.0;

        if (!Boolean.TRUE.equals(leaveType.getIsActive())) {
            validationErrors.add("The selected leave type is inactive");
        }
        if (policy == null) {
            validationErrors.add("No active policy is configured for the selected leave type");
        }
        if (emp.getJoiningDate() == null) {
            validationErrors.add("Your joining date is missing. Contact HR to update it");
        }

        boolean halfDay = Boolean.TRUE.equals(request.getIsHalfDay());
        LocalDate startDate = request.getStartDate();
        LocalDate endDate = halfDay ? startDate : request.getEndDate();

        double chargeableDays = 0.0;
        LocalDate joiningBackOn = null;
        String joiningBackOnNote = null;

        if (startDate != null && endDate != null) {
            if (startDate.getYear() != endDate.getYear()) {
                validationErrors.add("Submit separate leave requests for dates in different years");
            }
            if (emp.getJoiningDate() != null && startDate.isBefore(emp.getJoiningDate())) {
                validationErrors.add("Leave must start on or after your recorded joining date");
            }

            if (policy != null) {
                LeaveApplyRequest probe = new LeaveApplyRequest();
                probe.setLeaveTypeId(leaveType.getId());
                probe.setStartDate(startDate);
                probe.setEndDate(endDate);
                probe.setIsHalfDay(halfDay);
                probe.setHalfDaySession(request.getHalfDaySession());

                try {
                    policyEngine.validate(probe, emp, policy);
                } catch (ResponseStatusException ex) {
                    if (ex.getReason() != null) {
                        validationErrors.add(ex.getReason());
                    }
                }

                if (!startDate.isAfter(endDate)) {
                    chargeableDays = policyEngine.calculateLeaveDays(probe, emp, policy);
                    if (chargeableDays <= 0) {
                        validationErrors.add("The selected dates do not contain any chargeable leave days");
                    }
                    if (leaveRepo.existsByEmployeeAndDateRange(emp.getId(), startDate, endDate)) {
                        validationErrors.add("Leave already exists for the selected dates");
                    }
                    joiningBackOn = policyEngine.calculateJoiningBackOn(
                            startDate, endDate, halfDay, request.getHalfDaySession(), emp);
                    joiningBackOnNote = (halfDay && request.getHalfDaySession() == HalfDaySession.MORNING)
                            ? "Same day (Afternoon)"
                            : "Next working day";
                }
            }

            if (balance == null) {
                validationErrors.add("No leave balance is configured for " + balanceYear);
            } else if (chargeableDays > 0 && available < chargeableDays) {
                validationErrors.add("Insufficient leave balance for selected dates");
            }
        }

        boolean valid = startDate != null && endDate != null && validationErrors.isEmpty();

        return LeavePreviewResponse.builder()
                .valid(valid)
                .leaveTypeId(leaveType.getId())
                .leaveTypeName(leaveType.getName())
                .chargeableDays(chargeableDays)
                .annualEntitlement(annualEntitlement)
                .creditedEntitlement(credited)
                .carriedForward(carriedForward)
                .used(used)
                .availableBalance(available)
                .balanceYear(balanceYear)
                .joiningDate(emp.getJoiningDate())
                .reportingManagerName(managerName)
                .joiningBackOn(joiningBackOn)
                .joiningBackOnNote(joiningBackOnNote)
                .validationErrors(validationErrors)
                .build();
    }
}
