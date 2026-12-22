
package com.hrms.EmployeeVerification.application;

import com.hrms.EmployeeVerification.domain.*;
import com.hrms.EmployeeVerification.dto.VerificationReviewReq;
import com.hrms.EmployeeVerification.infrastructure.EmployeeVerificationRepository;
import com.hrms.attendance.application.AttendanceCalendarSupport;
import com.hrms.attendance.domain.Attendance;
import com.hrms.attendance.domain.AttendanceStatus;
import com.hrms.attendance.infrastructure.AttendanceRepository;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ReviewVerificationUseCase {

    private final EmployeeVerificationRepository verificationRepo;
    private final EmployeeRepository employeeRepo;
    private final AttendanceRepository attendanceRepo;
    private final AttendanceCalendarSupport calendarSupport;

    @Transactional
    public String execute(
            Long requestId,
            String hrEmail,
            VerificationReviewReq dto) {

        Employee reviewer = employeeRepo.findByEmailAndIsDeletedFalse(hrEmail)
                .or(() -> employeeRepo.findByEmail(hrEmail))
                .filter(emp -> !Boolean.TRUE.equals(emp.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "Reviewer not found"));

        if (!VerificationScopeHelper.isHr(reviewer)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Only HR can approve or reject client site work requests");
        }

        EmployeeVerificationRequest request =
                verificationRepo.findLockedById(requestId)
                        .orElseThrow(() ->
                                new IllegalArgumentException(
                                        "Verification request not found"));

        if (Boolean.TRUE.equals(request.getIsDeleted())) {
            throw new IllegalStateException("Request is deleted");
        }

        if (!VerificationScopeHelper.isEmployeeUnderHr(reviewer, request.getEmployee())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "HR can only review client site work requests for assigned employees");
        }

        if (request.getStatus() !=
                VerificationStatus.PENDING_VERIFICATION) {
            throw new IllegalStateException(
                    "Request already processed");
        }

        String decision = dto.getDecision()
                .trim().toUpperCase(Locale.ROOT);

        switch (decision) {
            case "APPROVE", "APPROVED" -> {
                request.setStatus(VerificationStatus.APPROVED);
                request.setRejectionReason(null);
            }
            case "REJECT", "REJECTED" -> {
                if (dto.getRejectionReason() == null ||
                        dto.getRejectionReason().isBlank()) {
                    throw new IllegalArgumentException(
                            "Rejection reason required");
                }

                request.setStatus(VerificationStatus.REJECTED);
                request.setRejectionReason(
                        dto.getRejectionReason());
            }
            default -> throw new IllegalArgumentException(
                    "Decision must be APPROVE or REJECT");
        }

        request.setReviewedBy(hrEmail);
        request.setReviewedAt(LocalDateTime.now());

        verificationRepo.save(request);

        if (request.getStatus() == VerificationStatus.APPROVED) {
            syncAttendanceOnClientSiteApproval(request, hrEmail);
        }

        return request.getStatus().name();
    }

    private void syncAttendanceOnClientSiteApproval(EmployeeVerificationRequest request, String actorEmail) {
        if (request == null || request.getEmployee() == null) {
            return;
        }
        Set<LocalDate> visitDates = calendarSupport.parseDatesJson(request.getDatesJson());
        for (LocalDate date : visitDates) {
            // Do not silently overwrite an approved full-day leave
            boolean onApprovedFullDayLeave = calendarSupport
                    .getApprovedLeaves(request.getEmployee(), date, date)
                    .stream()
                    .anyMatch(lv -> !calendarSupport.isHalfDayLeave(lv));
            if (onApprovedFullDayLeave) {
                continue;
            }

            Attendance existing = attendanceRepo
                    .findByEmployeeAndDateForUpdate(request.getEmployee(), date)
                    .orElse(null);

            if (existing != null && !Boolean.TRUE.equals(existing.getIsDeleted())) {
                if (existing.getStatus() == AttendanceStatus.LEAVE || existing.getStatus() == AttendanceStatus.HOLIDAY) {
                    continue;
                }
                if (existing.getStatus() == AttendanceStatus.PRESENT) {
                    // Already PRESENT — idempotent, preserve all timestamps & flags
                    continue;
                }
                // Reconcile ABSENT or HALF_DAY to PRESENT while preserving actual punch timestamps/hours/flags
                existing.setStatus(AttendanceStatus.PRESENT);
                existing.setIsManualEntry(true);
                existing.setUpdatedBy(actorEmail);
                attendanceRepo.save(existing);
                continue;
            }

            Attendance target = existing != null ? existing : new Attendance();
            target.setEmployee(request.getEmployee());
            target.setDate(date);
            target.setStatus(AttendanceStatus.PRESENT);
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
}
