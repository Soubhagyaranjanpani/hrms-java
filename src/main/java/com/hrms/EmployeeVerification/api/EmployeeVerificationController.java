
package com.hrms.EmployeeVerification.api;

import com.hrms.EmployeeVerification.application.ApplyVerificationUseCase;
import com.hrms.EmployeeVerification.application.GetVerificationsUseCase;
import com.hrms.EmployeeVerification.application.ReviewVerificationUseCase;
import com.hrms.EmployeeVerification.dto.SubmitVerificationDto;
import com.hrms.EmployeeVerification.dto.VerificationRequestResponse;
import com.hrms.EmployeeVerification.dto.VerificationReviewReq;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/employee-verification")
@RequiredArgsConstructor
public class EmployeeVerificationController {

    private final ApplyVerificationUseCase applyUseCase;
    private final ReviewVerificationUseCase reviewUseCase;
    private final GetVerificationsUseCase getVerificationsUseCase;

    @PostMapping("/apply")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> apply(
            Principal principal,
            @Valid @RequestBody SubmitVerificationDto dto) {

        Long id = applyUseCase.execute(
                principal.getName(), dto);

        return ResponseEntity.ok(Map.of(
                "message", "Request submitted successfully",
                "requestId", id,
                "status", "PENDING_VERIFICATION"
        ));
    }

    @GetMapping("/my")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<VerificationRequestResponse>> myRequests(Principal principal) {
        return ResponseEntity.ok(getVerificationsUseCase.getMyRequests(principal.getName()));
    }

    @GetMapping("/requests")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN','ROLE_HR','ADMIN','HR','Admin','Hr','ROLE_Admin','ROLE_Hr')")
    public ResponseEntity<List<VerificationRequestResponse>> hrOrAdminRequests(Principal principal) {
        return ResponseEntity.ok(getVerificationsUseCase.getScopedRequests(principal.getName()));
    }

    @GetMapping("/all")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN','ROLE_HR','ADMIN','HR','Admin','Hr','ROLE_Admin','ROLE_Hr')")
    public ResponseEntity<List<VerificationRequestResponse>> allRequests(Principal principal) {
        return ResponseEntity.ok(getVerificationsUseCase.getScopedRequests(principal.getName()));
    }

    @GetMapping("/pending-count")
    @PreAuthorize("hasAnyAuthority('ROLE_ADMIN','ROLE_HR','ADMIN','HR','Admin','Hr','ROLE_Admin','ROLE_Hr')")
    public ResponseEntity<?> pendingCount(Principal principal) {
        long count = getVerificationsUseCase.getScopedPendingCount(principal.getName());
        return ResponseEntity.ok(Map.of("pendingCount", count));
    }
    @PutMapping("/review/{id}")
    @PreAuthorize("hasAnyAuthority('ROLE_HR','HR','Hr','ROLE_Hr')")
    public ResponseEntity<?> review(
            @PathVariable Long id,
            Principal principal,
            @Valid @RequestBody VerificationReviewReq dto) {

        String status = reviewUseCase.execute(
                id, principal.getName(), dto);

        return ResponseEntity.ok(Map.of(
                "requestId", id,
                "status", status
        ));
    }
}
