
package com.hrms.EmployeeVerification.application;

import com.hrms.EmployeeVerification.domain.*;
import com.hrms.EmployeeVerification.dto.VerificationReviewReq;
import com.hrms.EmployeeVerification.infrastructure.EmployeeVerificationRepository;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class ReviewVerificationUseCase {

    private final EmployeeVerificationRepository verificationRepo;
    private final EmployeeRepository employeeRepo;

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

        return request.getStatus().name();
    }
}
