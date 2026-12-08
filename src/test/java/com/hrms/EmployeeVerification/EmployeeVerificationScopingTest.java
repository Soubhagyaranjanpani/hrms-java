package com.hrms.EmployeeVerification;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.EmployeeVerification.api.EmployeeVerificationController;
import com.hrms.EmployeeVerification.application.ApplyVerificationUseCase;
import com.hrms.EmployeeVerification.application.GetVerificationsUseCase;
import com.hrms.EmployeeVerification.application.ReviewVerificationUseCase;
import com.hrms.EmployeeVerification.domain.EmployeeVerificationRequest;
import com.hrms.EmployeeVerification.domain.VerificationStatus;
import com.hrms.EmployeeVerification.dto.VerificationRequestResponse;
import com.hrms.EmployeeVerification.dto.VerificationReviewReq;
import com.hrms.EmployeeVerification.infrastructure.EmployeeVerificationRepository;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.master.domain.Branch;
import com.hrms.master.domain.Department;
import com.hrms.master.domain.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringJUnitConfig(EmployeeVerificationScopingTest.TestConfig.class)
class EmployeeVerificationScopingTest {

    @Configuration
    @EnableMethodSecurity(prePostEnabled = true)
    static class TestConfig {
        @Bean
        ApplyVerificationUseCase applyUseCase() {
            return mock(ApplyVerificationUseCase.class);
        }

        @Bean
        ReviewVerificationUseCase reviewUseCase() {
            return mock(ReviewVerificationUseCase.class);
        }

        @Bean
        GetVerificationsUseCase getVerificationsUseCase() {
            return mock(GetVerificationsUseCase.class);
        }

        @Bean
        EmployeeVerificationController employeeVerificationController(
                ApplyVerificationUseCase applyUseCase,
                ReviewVerificationUseCase reviewUseCase,
                GetVerificationsUseCase getVerificationsUseCase) {
            return new EmployeeVerificationController(applyUseCase, reviewUseCase, getVerificationsUseCase);
        }
    }

    @Autowired
    private EmployeeVerificationController controller;

    @Autowired
    private ReviewVerificationUseCase mockedReviewUseCase;

    @Autowired
    private GetVerificationsUseCase mockedGetUseCase;

    private static Role role(String name) {
        Role r = new Role();
        r.setName(name);
        return r;
    }

    private static Branch branch(Long id, String name) {
        Branch b = new Branch();
        b.setId(id);
        b.setName(name);
        return b;
    }

    private static Department dept(Long id, String name, Branch b) {
        Department d = new Department();
        d.setId(id);
        d.setName(name);
        d.setBranch(b);
        return d;
    }

    private static Employee emp(Long id, String email, String firstName, Role role, Branch b, Department d, Employee mgr) {
        Employee e = new Employee();
        e.setId(id);
        e.setEmail(email);
        e.setFirstName(firstName);
        e.setLastName("User");
        e.setEmployeeCode("EMP-" + id);
        e.setRole(role);
        e.setBranch(b);
        e.setDepartment(d);
        e.setManager(mgr);
        e.setIsDeleted(false);
        e.setIsActive(true);
        return e;
    }

    private static EmployeeVerificationRequest req(Long id, Employee employee, String client, VerificationStatus status) {
        EmployeeVerificationRequest r = new EmployeeVerificationRequest();
        r.setId(id);
        r.setEmployee(employee);
        r.setClientName(client);
        r.setSiteLocation("Client HQ");
        r.setPurposeDescription("On-site work");
        r.setDatesJson("[\"2026-12-08\"]");
        r.setTotalDays(1);
        r.setStatus(status);
        r.setCreatedAt(LocalDateTime.now());
        r.setIsDeleted(false);
        return r;
    }

    @Test
    void getVerificationsUseCase_scopesByEmployeeHrAndAdmin() {
        EmployeeVerificationRepository verRepo = mock(EmployeeVerificationRepository.class);
        EmployeeRepository empRepo = mock(EmployeeRepository.class);
        GetVerificationsUseCase uc = new GetVerificationsUseCase(verRepo, empRepo, new ObjectMapper());

        Branch mumbai = branch(1L, "Mumbai");
        Branch delhi = branch(2L, "Delhi");
        Department engMumbai = dept(10L, "Engineering", mumbai);
        Department hrMumbaiDept = dept(11L, "HR", mumbai);
        Department engDelhi = dept(20L, "Engineering", delhi);

        Employee admin = emp(1L, "admin@corp.com", "Admin", role("Admin"), mumbai, engMumbai, null);
        Employee hrMumbai = emp(2L, "hrmumbai@corp.com", "HrMumbai", role("Hr"), mumbai, hrMumbaiDept, null);
        Employee empMumbai = emp(3L, "alice@corp.com", "Alice", role("Employee"), mumbai, engMumbai, null);
        Employee empDelhi = emp(4L, "bob@corp.com", "Bob", role("Employee"), delhi, engDelhi, null);
        Employee empDirectUnderHr = emp(5L, "charlie@corp.com", "Charlie", role("Employee"), delhi, engDelhi, hrMumbai);

        EmployeeVerificationRequest rAlice = req(101L, empMumbai, "Acme", VerificationStatus.PENDING_VERIFICATION);
        EmployeeVerificationRequest rBob = req(102L, empDelhi, "Beta", VerificationStatus.PENDING_VERIFICATION);
        EmployeeVerificationRequest rCharlie = req(103L, empDirectUnderHr, "Gamma", VerificationStatus.APPROVED);
        EmployeeVerificationRequest rHrSelf = req(104L, hrMumbai, "Delta", VerificationStatus.PENDING_VERIFICATION);

        when(empRepo.findByEmailAndIsDeletedFalse("alice@corp.com")).thenReturn(Optional.of(empMumbai));
        when(empRepo.findByEmailAndIsDeletedFalse("hrmumbai@corp.com")).thenReturn(Optional.of(hrMumbai));
        when(empRepo.findByEmailAndIsDeletedFalse("admin@corp.com")).thenReturn(Optional.of(admin));

        when(verRepo.findByEmployee_IdAndIsDeletedFalseOrderByCreatedAtDesc(3L)).thenReturn(List.of(rAlice));
        when(verRepo.findAllActiveWithEmployee()).thenReturn(List.of(rAlice, rBob, rCharlie, rHrSelf));
        when(verRepo.countByStatusAndIsDeletedFalse(VerificationStatus.PENDING_VERIFICATION)).thenReturn(3L);

        // 1. Individual employee sees only own submission
        List<VerificationRequestResponse> aliceList = uc.getMyRequests("alice@corp.com");
        assertEquals(1, aliceList.size());
        assertEquals(101L, aliceList.get(0).getId());

        // 2. HR sees only her employees (same branch Alice + direct report Charlie), NOT Bob (Delhi) and NOT her own self-request
        List<VerificationRequestResponse> hrList = uc.getScopedRequests("hrmumbai@corp.com");
        assertEquals(List.of(101L, 103L), hrList.stream().map(VerificationRequestResponse::getId).toList());
        assertEquals(1L, uc.getScopedPendingCount("hrmumbai@corp.com"));

        // 3. Admin sees all submissions across all employees
        List<VerificationRequestResponse> adminList = uc.getScopedRequests("admin@corp.com");
        assertEquals(4, adminList.size());
        assertEquals(3L, uc.getScopedPendingCount("admin@corp.com"));
    }

    @Test
    void reviewVerificationUseCase_allowsAssignedHrAndForbidsAdminOrUnassignedHr() {
        EmployeeVerificationRepository verRepo = mock(EmployeeVerificationRepository.class);
        EmployeeRepository empRepo = mock(EmployeeRepository.class);
        ReviewVerificationUseCase uc = new ReviewVerificationUseCase(verRepo, empRepo);

        Branch mumbai = branch(1L, "Mumbai");
        Branch delhi = branch(2L, "Delhi");
        Department engMumbai = dept(10L, "Engineering", mumbai);
        Department engDelhi = dept(20L, "Engineering", delhi);

        Employee admin = emp(1L, "admin@corp.com", "Admin", role("Admin"), mumbai, engMumbai, null);
        Employee hrMumbai = emp(2L, "hrmumbai@corp.com", "HrMumbai", role("Hr"), mumbai, engMumbai, null);
        Employee hrDelhi = emp(6L, "hrdelhi@corp.com", "HrDelhi", role("Hr"), delhi, engDelhi, null);
        Employee empMumbai = emp(3L, "alice@corp.com", "Alice", role("Employee"), mumbai, engMumbai, null);

        EmployeeVerificationRequest pendingReq = req(201L, empMumbai, "Acme", VerificationStatus.PENDING_VERIFICATION);

        when(empRepo.findByEmailAndIsDeletedFalse("admin@corp.com")).thenReturn(Optional.of(admin));
        when(empRepo.findByEmailAndIsDeletedFalse("hrmumbai@corp.com")).thenReturn(Optional.of(hrMumbai));
        when(empRepo.findByEmailAndIsDeletedFalse("hrdelhi@corp.com")).thenReturn(Optional.of(hrDelhi));
        when(verRepo.findLockedById(201L)).thenReturn(Optional.of(pendingReq));

        VerificationReviewReq approveDto = new VerificationReviewReq();
        approveDto.setDecision("APPROVE");

        // Admin cannot approve
        ResponseStatusException adminEx = assertThrows(ResponseStatusException.class,
                () -> uc.execute(201L, "admin@corp.com", approveDto));
        assertEquals(403, adminEx.getStatusCode().value());

        // HR from another branch cannot approve
        ResponseStatusException otherHrEx = assertThrows(ResponseStatusException.class,
                () -> uc.execute(201L, "hrdelhi@corp.com", approveDto));
        assertEquals(403, otherHrEx.getStatusCode().value());

        // Assigned HR approves successfully
        String newStatus = uc.execute(201L, "hrmumbai@corp.com", approveDto);
        assertEquals("APPROVED", newStatus);
        assertEquals("hrmumbai@corp.com", pendingReq.getReviewedBy());
        verify(verRepo).save(pendingReq);
    }

    @Test
    @WithMockUser(username = "admin@corp.com", authorities = {"ROLE_ADMIN"})
    void controller_blocksAdminFromReviewEndpointAndAllowsAllView() {
        VerificationReviewReq dto = new VerificationReviewReq();
        dto.setDecision("APPROVE");
        Principal p = () -> "admin@corp.com";

        assertThrows(AccessDeniedException.class, () -> controller.review(1L, p, dto));

        when(mockedGetUseCase.getScopedRequests("admin@corp.com")).thenReturn(List.of());
        assertEquals(200, controller.allRequests(p).getStatusCode().value());
    }

    @Test
    @WithMockUser(username = "hrmumbai@corp.com", authorities = {"ROLE_HR"})
    void controller_allowsHrToCallReviewEndpoint() {
        VerificationReviewReq dto = new VerificationReviewReq();
        dto.setDecision("REJECT");
        dto.setRejectionReason("Unverified");
        Principal p = () -> "hrmumbai@corp.com";

        when(mockedReviewUseCase.execute(1L, "hrmumbai@corp.com", dto)).thenReturn("REJECTED");
        var resp = controller.review(1L, p, dto);
        assertEquals(200, resp.getStatusCode().value());
    }

    @Test
    @WithMockUser(username = "alice@corp.com", authorities = {"ROLE_EMPLOYEE"})
    void controller_blocksEmployeeFromAllOrRequestsAndAllowsMy() {
        Principal p = () -> "alice@corp.com";

        assertThrows(AccessDeniedException.class, () -> controller.allRequests(p));
        assertThrows(AccessDeniedException.class, () -> controller.hrOrAdminRequests(p));

        when(mockedGetUseCase.getMyRequests("alice@corp.com")).thenReturn(List.of());
        assertEquals(200, controller.myRequests(p).getStatusCode().value());
    }

    @Test
    void getVerificationsUseCase_allowsEmployeeWithNullIsDeleted() {
        EmployeeVerificationRepository verRepo = mock(EmployeeVerificationRepository.class);
        EmployeeRepository empRepo = mock(EmployeeRepository.class);
        GetVerificationsUseCase uc = new GetVerificationsUseCase(verRepo, empRepo, new ObjectMapper());

        Employee alice = emp(3L, "alice@corp.com", "Alice", role("Employee"), null, null, null);
        alice.setIsDeleted(null);

        EmployeeVerificationRequest rAlice = req(101L, alice, "Acme", VerificationStatus.PENDING_VERIFICATION);

        when(empRepo.findByEmailAndIsDeletedFalse("alice@corp.com")).thenReturn(Optional.empty());
        when(empRepo.findByEmail("alice@corp.com")).thenReturn(Optional.of(alice));
        when(verRepo.findByEmployee_IdAndIsDeletedFalseOrderByCreatedAtDesc(3L)).thenReturn(List.of(rAlice));

        List<VerificationRequestResponse> result = uc.getMyRequests("alice@corp.com");
        assertEquals(1, result.size());
        assertEquals(101L, result.get(0).getId());
    }
}
