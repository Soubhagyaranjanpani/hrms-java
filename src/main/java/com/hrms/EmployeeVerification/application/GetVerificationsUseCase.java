package com.hrms.EmployeeVerification.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.EmployeeVerification.domain.EmployeeVerificationRequest;
import com.hrms.EmployeeVerification.domain.VerificationStatus;
import com.hrms.EmployeeVerification.dto.VerificationRequestResponse;
import com.hrms.EmployeeVerification.infrastructure.EmployeeVerificationRepository;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class GetVerificationsUseCase {

    private final EmployeeVerificationRepository verificationRepo;
    private final EmployeeRepository employeeRepo;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public List<VerificationRequestResponse> getMyRequests(String email) {
        Employee me = resolveCurrentEmployee(email);
        return verificationRepo.findByEmployee_IdAndIsDeletedFalseOrderByCreatedAtDesc(me.getId())
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<VerificationRequestResponse> getScopedRequests(String email) {
        Employee viewer = resolveCurrentEmployee(email);
        List<EmployeeVerificationRequest> all = verificationRepo.findAllActiveWithEmployee();

        if (VerificationScopeHelper.isAdmin(viewer)) {
            return all.stream().map(this::toResponse).toList();
        }
        if (VerificationScopeHelper.isHr(viewer)) {
            return all.stream()
                    .filter(r -> VerificationScopeHelper.isEmployeeUnderHr(viewer, r.getEmployee()))
                    .map(this::toResponse)
                    .toList();
        }
        // Individual employees / managers only ever see their own submissions
        return all.stream()
                .filter(r -> r.getEmployee() != null && viewer.getId().equals(r.getEmployee().getId()))
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public long getScopedPendingCount(String email) {
        Employee viewer = resolveCurrentEmployee(email);
        if (VerificationScopeHelper.isAdmin(viewer)) {
            return verificationRepo.countByStatusAndIsDeletedFalse(VerificationStatus.PENDING_VERIFICATION);
        }
        if (VerificationScopeHelper.isHr(viewer)) {
            return verificationRepo.findAllActiveWithEmployee().stream()
                    .filter(r -> r.getStatus() == VerificationStatus.PENDING_VERIFICATION)
                    .filter(r -> VerificationScopeHelper.isEmployeeUnderHr(viewer, r.getEmployee()))
                    .count();
        }
        return 0L;
    }

    private Employee resolveCurrentEmployee(String email) {
        if (email == null || email.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authenticated user required");
        }
        return employeeRepo.findByEmailAndIsDeletedFalse(email)
                .or(() -> employeeRepo.findByEmail(email))
                .filter(emp -> !Boolean.TRUE.equals(emp.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Employee not found: " + email));
    }

    private VerificationRequestResponse toResponse(EmployeeVerificationRequest req) {
        VerificationRequestResponse res = new VerificationRequestResponse();
        res.setId(req.getId());

        Employee emp = req.getEmployee();
        if (emp != null) {
            res.setEmployeeId(emp.getId());
            res.setSubmittedBy(emp.getEmail());
            res.setSubmittedByName(emp.getFullName());
            res.setEmployeeCode(emp.getEmployeeCode());
            if (emp.getRole() != null) {
                res.setRoleName(emp.getRole().getName());
            }
            if (emp.getDepartment() != null) {
                res.setDepartmentId(emp.getDepartment().getId());
                res.setDepartment(emp.getDepartment().getName());
            }
            if (emp.getBranch() != null) {
                res.setBranchId(emp.getBranch().getId());
                res.setBranch(emp.getBranch().getName());
            } else if (emp.getDepartment() != null && emp.getDepartment().getBranch() != null) {
                res.setBranchId(emp.getDepartment().getBranch().getId());
                res.setBranch(emp.getDepartment().getBranch().getName());
            }
            if (emp.getManager() != null) {
                res.setManagerId(emp.getManager().getId());
            }
        }

        res.setClientName(req.getClientName());
        res.setProjectName(req.getProjectName());
        res.setSiteLocation(req.getSiteLocation());
        res.setContactPerson(req.getContactPerson());
        res.setPurposeDescription(req.getPurposeDescription());
        res.setDates(parseDates(req.getDatesJson()));
        res.setTotalDays(req.getTotalDays());
        res.setStatus(req.getStatus() != null ? req.getStatus().name() : VerificationStatus.PENDING_VERIFICATION.name());
        res.setRejectionReason(req.getRejectionReason());
        res.setReviewedBy(req.getReviewedBy());
        res.setReviewedAt(req.getReviewedAt());
        res.setSubmittedAt(req.getCreatedAt());
        return res;
    }

    private List<LocalDate> parseDates(String datesJson) {
        List<LocalDate> result = new ArrayList<>();
        if (datesJson == null || datesJson.isBlank()) {
            return result;
        }
        try {
            JsonNode root = objectMapper.readTree(datesJson);
            if (root != null && root.isArray()) {
                for (JsonNode node : root) {
                    if (node.isTextual()) {
                        String text = node.asText().trim();
                        if (text.length() >= 10) {
                            result.add(LocalDate.parse(text.substring(0, 10)));
                        }
                    } else if (node.isArray() && node.size() >= 3) {
                        result.add(LocalDate.of(node.get(0).asInt(), node.get(1).asInt(), node.get(2).asInt()));
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("Unable to parse datesJson: {}", ex.getMessage());
        }
        return result;
    }
}
