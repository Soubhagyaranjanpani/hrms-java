package com.hrms.leave;

import com.hrms.attendance.domain.Attendance;
import com.hrms.attendance.infrastructure.AttendanceRepository;
import com.hrms.audit.application.AuditLogService;
import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.application.ApplyLeaveUseCase;
import com.hrms.leave.application.ApproveLeaveUseCase;
import com.hrms.leave.application.LeaveScopeHelper;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.domain.LeaveApprovalConfig;
import com.hrms.leave.domain.LeaveApprovalHistory;
import com.hrms.leave.domain.LeaveBalance;
import com.hrms.leave.domain.LeavePolicy;
import com.hrms.leave.domain.LeaveType;
import com.hrms.leave.domain.enums.ApprovalRoleType;
import com.hrms.leave.domain.enums.LeaveStatus;
import com.hrms.leave.dto.LeaveApplyRequest;
import com.hrms.leave.dto.LeaveApprovalRequest;
import com.hrms.leave.engine.ApproverResolver;
import com.hrms.leave.engine.ApproverResolverImpl;
import com.hrms.leave.engine.LeavePolicyEngine;
import com.hrms.leave.infrastructure.LeaveApprovalConfigRepository;
import com.hrms.leave.infrastructure.LeaveApprovalHistoryRepository;
import com.hrms.leave.infrastructure.LeaveBalanceRepository;
import com.hrms.leave.infrastructure.LeavePolicyRepository;
import com.hrms.leave.infrastructure.LeaveRepository;
import com.hrms.leave.infrastructure.LeaveTypeRepository;
import com.hrms.master.domain.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class LeaveApprovalWorkflowTest {

    private EmployeeRepository employeeRepo;
    private LeaveTypeRepository leaveTypeRepo;
    private LeaveRepository leaveRepo;
    private LeaveBalanceRepository balanceRepo;
    private LeavePolicyRepository policyRepo;
    private LeaveApprovalConfigRepository configRepo;
    private LeaveApprovalHistoryRepository historyRepo;
    private AttendanceRepository attendanceRepo;
    private AuditLogService auditLogService;
    private LeavePolicyEngine policyEngine;
    private LeaveScopeHelper scopeHelper;
    private ApproverResolver approverResolver;

    private ApplyLeaveUseCase applyLeaveUseCase;
    private ApproveLeaveUseCase approveLeaveUseCase;

    private Employee emp;
    private Employee manager;
    private Employee hr;
    private Employee admin;
    private LeaveType casualLeave;
    private LeavePolicy activePolicy;
    private List<Leave> savedLeaves;
    private List<LeaveApprovalHistory> savedHistories;

    @BeforeEach
    void setUp() {
        employeeRepo = mock(EmployeeRepository.class);
        leaveTypeRepo = mock(LeaveTypeRepository.class);
        leaveRepo = mock(LeaveRepository.class);
        balanceRepo = mock(LeaveBalanceRepository.class);
        policyRepo = mock(LeavePolicyRepository.class);
        configRepo = mock(LeaveApprovalConfigRepository.class);
        historyRepo = mock(LeaveApprovalHistoryRepository.class);
        attendanceRepo = mock(AttendanceRepository.class);
        auditLogService = mock(AuditLogService.class);
        policyEngine = mock(LeavePolicyEngine.class);

        scopeHelper = new LeaveScopeHelper();
        approverResolver = new ApproverResolverImpl(employeeRepo, scopeHelper);

        applyLeaveUseCase = new ApplyLeaveUseCase(
                employeeRepo, leaveTypeRepo, leaveRepo, balanceRepo,
                policyRepo, configRepo, approverResolver, auditLogService,
                policyEngine, scopeHelper
        );
        approveLeaveUseCase = new ApproveLeaveUseCase(
                leaveRepo, employeeRepo, policyRepo, historyRepo,
                balanceRepo, configRepo, attendanceRepo, approverResolver,
                policyEngine, auditLogService, scopeHelper
        );

        Role empRole = role(1L, "EMPLOYEE");
        Role managerRole = role(2L, "MANAGER");
        Role hrRole = role(3L, "HR");
        Role adminRole = role(4L, "ADMIN");

        admin = employee(1L, "admin@hrms.test", "Admin User", adminRole, null);
        manager = employee(2L, "manager@hrms.test", "Alex Manager", managerRole, null);
        hr = employee(3L, "hr@hrms.test", "Nina HR", hrRole, manager);
        emp = employee(4L, "emp@hrms.test", "Priya Dev", empRole, manager);

        casualLeave = new LeaveType();
        casualLeave.setId(10L);
        casualLeave.setName("CASUAL");
        casualLeave.setIsActive(true);

        activePolicy = new LeavePolicy();
        activePolicy.setId(20L);
        activePolicy.setLeaveType(casualLeave);
        activePolicy.setIsActive(true);

        savedLeaves = new ArrayList<>();
        savedHistories = new ArrayList<>();

        when(employeeRepo.findByEmail(emp.getEmail())).thenReturn(Optional.of(emp));
        when(employeeRepo.findByEmail(manager.getEmail())).thenReturn(Optional.of(manager));
        when(employeeRepo.findByEmail(hr.getEmail())).thenReturn(Optional.of(hr));
        when(employeeRepo.findByEmail(admin.getEmail())).thenReturn(Optional.of(admin));
        when(employeeRepo.findByIsActiveTrueAndIsDeletedFalse()).thenReturn(List.of(admin, manager, hr, emp));

        when(leaveTypeRepo.findById(10L)).thenReturn(Optional.of(casualLeave));
        when(policyRepo.findByLeaveTypeAndIsActiveTrue(casualLeave)).thenReturn(Optional.of(activePolicy));
        when(configRepo.findByLeaveTypeAndIsActiveTrueOrderByLevelAsc(casualLeave)).thenReturn(twoStageConfigs());

        when(policyEngine.calculateLeaveDays(any(), any(), any())).thenReturn(1.0);
        when(policyEngine.resolveChargeableDates(any(), any()))
                .thenReturn(Set.of(LocalDate.of(2026, 12, 22)));
        when(leaveRepo.existsByEmployeeAndDateRange(any(), any(), any())).thenReturn(false);

        when(leaveRepo.save(any(Leave.class))).thenAnswer(inv -> {
            Leave l = inv.getArgument(0);
            if (l.getId() == null) {
                l.setId((long) (savedLeaves.size() + 1));
            }
            savedLeaves.add(l);
            return l;
        });
        when(leaveRepo.findByIdForUpdate(any())).thenAnswer(inv -> {
            Long id = inv.getArgument(0);
            return savedLeaves.stream().filter(l -> id.equals(l.getId())).reduce((a, b) -> b);
        });
        when(historyRepo.save(any(LeaveApprovalHistory.class))).thenAnswer(inv -> {
            LeaveApprovalHistory h = inv.getArgument(0);
            savedHistories.add(h);
            return h;
        });
        when(historyRepo.existsByLeaveAndApproverAndLevel(any(), any(), anyInt())).thenReturn(false);
        when(attendanceRepo.findByEmployeeAndDateForUpdate(any(), any())).thenReturn(Optional.empty());
        when(attendanceRepo.save(any(Attendance.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void employeeLeave_usesTwoLevels_managerThenHr() {
        LeaveBalance bal = balance(emp, 10.0, 0.0);
        when(balanceRepo.findByEmployeeAndLeaveTypeAndYear(emp, casualLeave, 2026)).thenReturn(Optional.of(bal));
        when(balanceRepo.findForUpdate(emp, casualLeave, 2026)).thenReturn(Optional.of(bal));

        applyLeaveUseCase.execute(applyRequest(), principal(emp.getEmail()));

        Leave leave = savedLeaves.get(savedLeaves.size() - 1);
        assertEquals(LeaveStatus.PENDING, leave.getStatus());
        assertEquals(1, leave.getCurrentApprovalLevel());
        assertEquals(manager.getId(), leave.getCurrentApprover().getId());

        // Level 1: Manager approves -> moves to PENDING_L2 (HR)
        String l1Msg = approveLeaveUseCase.execute(approveRequest(leave.getId(), "OK L1"), principal(manager.getEmail()));
        assertTrue(l1Msg.contains("forwarded to HR"));
        assertEquals(LeaveStatus.PENDING_L2, leave.getStatus());
        assertEquals(2, leave.getCurrentApprovalLevel());
        assertEquals(hr.getId(), leave.getCurrentApprover().getId());
        assertEquals(0.0, bal.getUsed());
        assertEquals(10.0, bal.getRemaining());

        // Level 2: HR approves -> APPROVED
        String l2Msg = approveLeaveUseCase.execute(approveRequest(leave.getId(), "OK L2"), principal(hr.getEmail()));
        assertEquals("Leave approved successfully", l2Msg);
        assertEquals(LeaveStatus.APPROVED, leave.getStatus());
        assertNull(leave.getCurrentApprover());
        assertEquals(1.0, bal.getUsed());
        assertEquals(9.0, bal.getRemaining());
        verify(attendanceRepo, times(1)).save(any(Attendance.class));
    }

    @Test
    void managerLeave_usesOneLevel_hrOnly() {
        LeaveBalance bal = balance(manager, 10.0, 0.0);
        when(balanceRepo.findByEmployeeAndLeaveTypeAndYear(manager, casualLeave, 2026)).thenReturn(Optional.of(bal));
        when(balanceRepo.findForUpdate(manager, casualLeave, 2026)).thenReturn(Optional.of(bal));

        applyLeaveUseCase.execute(applyRequest(), principal(manager.getEmail()));

        Leave leave = savedLeaves.get(savedLeaves.size() - 1);
        assertEquals(LeaveStatus.PENDING, leave.getStatus());
        assertEquals(1, leave.getCurrentApprovalLevel());
        assertEquals(hr.getId(), leave.getCurrentApprover().getId(), "Manager leave must go straight to HR");

        // HR approves -> APPROVED immediately (no Level 2 / no pending)
        String msg = approveLeaveUseCase.execute(approveRequest(leave.getId(), "Approved by HR"), principal(hr.getEmail()));
        assertEquals("Leave approved successfully", msg);
        assertEquals(LeaveStatus.APPROVED, leave.getStatus());
        assertNull(leave.getCurrentApprover());
        assertEquals(1.0, bal.getUsed());
        assertEquals(9.0, bal.getRemaining());
        verify(attendanceRepo, times(1)).save(any(Attendance.class));
    }

    @Test
    void hrLeave_usesOneLevel_managerOnly() {
        LeaveBalance bal = balance(hr, 10.0, 0.0);
        when(balanceRepo.findByEmployeeAndLeaveTypeAndYear(hr, casualLeave, 2026)).thenReturn(Optional.of(bal));
        when(balanceRepo.findForUpdate(hr, casualLeave, 2026)).thenReturn(Optional.of(bal));

        applyLeaveUseCase.execute(applyRequest(), principal(hr.getEmail()));

        Leave leave = savedLeaves.get(savedLeaves.size() - 1);
        assertEquals(LeaveStatus.PENDING, leave.getStatus());
        assertEquals(1, leave.getCurrentApprovalLevel());
        assertEquals(manager.getId(), leave.getCurrentApprover().getId(), "HR leave must go straight to reporting manager");

        // Manager approves -> APPROVED immediately (no Level 2 / no pending back to HR)
        String msg = approveLeaveUseCase.execute(approveRequest(leave.getId(), "Approved by Manager"), principal(manager.getEmail()));
        assertEquals("Leave approved successfully", msg);
        assertEquals(LeaveStatus.APPROVED, leave.getStatus());
        assertNull(leave.getCurrentApprover());
        assertEquals(1.0, bal.getUsed());
        assertEquals(9.0, bal.getRemaining());
        verify(attendanceRepo, times(1)).save(any(Attendance.class));
    }

    @Test
    void legacyLevel1LeaveAssignedToHr_finalizesDirectlyWithoutMakingPending() {
        LeaveBalance bal = balance(emp, 10.0, 0.0);
        when(balanceRepo.findForUpdate(emp, casualLeave, 2026)).thenReturn(Optional.of(bal));

        Leave legacy = new Leave();
        legacy.setId(99L);
        legacy.setEmployee(emp);
        legacy.setLeaveType(casualLeave);
        legacy.setStartDate(LocalDate.of(2026, 12, 22));
        legacy.setEndDate(LocalDate.of(2026, 12, 22));
        legacy.setTotalDays(1.0);
        legacy.setStatus(LeaveStatus.PENDING);
        legacy.setCurrentApprovalLevel(1);
        legacy.setCurrentApprover(hr);
        legacy.setIsDeleted(false);
        savedLeaves.add(legacy);

        String msg = approveLeaveUseCase.execute(approveRequest(99L, "HR direct approve"), principal(hr.getEmail()));
        assertEquals("Leave approved successfully", msg);
        assertEquals(LeaveStatus.APPROVED, legacy.getStatus());
        assertNull(legacy.getCurrentApprover());
        assertEquals(1.0, bal.getUsed());
        assertEquals(9.0, bal.getRemaining());
    }

    @Test
    void hrLeaveWithAdminOrMissingManager_isRejectedWithConflict_noCrossTeamFallback() {
        hr.setManager(admin);
        LeaveBalance bal = balance(hr, 10.0, 0.0);
        when(balanceRepo.findByEmployeeAndLeaveTypeAndYear(hr, casualLeave, 2026)).thenReturn(Optional.of(bal));

        ResponseStatusException adminMgrEx = assertThrows(ResponseStatusException.class,
                () -> applyLeaveUseCase.execute(applyRequest(), principal(hr.getEmail())));
        assertEquals(HttpStatus.CONFLICT, adminMgrEx.getStatusCode());

        hr.setManager(null);
        ResponseStatusException missingMgrEx = assertThrows(ResponseStatusException.class,
                () -> applyLeaveUseCase.execute(applyRequest(), principal(hr.getEmail())));
        assertEquals(HttpStatus.CONFLICT, missingMgrEx.getStatusCode());
    }

    @Test
    void hrScope_showsEmployeesInSameBranchAndHidesOtherBranches() {
        com.hrms.master.domain.Branch branch1 = new com.hrms.master.domain.Branch();
        branch1.setId(1L);
        com.hrms.master.domain.Branch branch2 = new com.hrms.master.domain.Branch();
        branch2.setId(2L);
        com.hrms.master.domain.Department deptHr = new com.hrms.master.domain.Department();
        deptHr.setId(100L);
        deptHr.setBranch(branch1);
        com.hrms.master.domain.Department deptIt = new com.hrms.master.domain.Department();
        deptIt.setId(200L);
        deptIt.setBranch(branch1);

        hr.setBranch(branch1);
        hr.setDepartment(deptHr);

        Employee sameBranchOtherDept = employee(10L, "itdelhi@hrms.test", "IT Delhi", emp.getRole(), manager);
        sameBranchOtherDept.setBranch(branch1);
        sameBranchOtherDept.setDepartment(deptIt);

        Employee otherBranchEmp = employee(11L, "otherbranch@hrms.test", "Other Branch", emp.getRole(), manager);
        otherBranchEmp.setBranch(branch2);
        otherBranchEmp.setDepartment(deptIt);

        assertTrue(scopeHelper.isEmployeeInHrScope(hr, sameBranchOtherDept), "HR must see employees in same branch");
        assertFalse(scopeHelper.isEmployeeInHrScope(hr, otherBranchEmp), "HR must NOT see employees in other branches");
    }

    @Test
    void adminCannotApproveAndSelfApprovalIsBlocked() {
        LeaveBalance bal = balance(hr, 10.0, 0.0);
        when(balanceRepo.findByEmployeeAndLeaveTypeAndYear(hr, casualLeave, 2026)).thenReturn(Optional.of(bal));
        applyLeaveUseCase.execute(applyRequest(), principal(hr.getEmail()));
        Leave leave = savedLeaves.get(savedLeaves.size() - 1);

        ResponseStatusException adminEx = assertThrows(ResponseStatusException.class,
                () -> approveLeaveUseCase.execute(approveRequest(leave.getId(), "nope"), principal(admin.getEmail())));
        assertEquals(HttpStatus.FORBIDDEN, adminEx.getStatusCode());

        ResponseStatusException selfEx = assertThrows(ResponseStatusException.class,
                () -> approveLeaveUseCase.execute(approveRequest(leave.getId(), "self"), principal(hr.getEmail())));
        assertEquals(HttpStatus.FORBIDDEN, selfEx.getStatusCode());
    }

    private Role role(Long id, String name) {
        Role r = new Role();
        r.setId(id);
        r.setName(name);
        return r;
    }

    private Employee employee(Long id, String email, String name, Role role, Employee manager) {
        Employee e = new Employee();
        e.setId(id);
        e.setEmail(email);
        e.setFirstName(name);
        e.setRole(role);
        e.setManager(manager);
        e.setJoiningDate(LocalDate.of(2024, 1, 1));
        e.setIsActive(true);
        e.setIsDeleted(false);
        return e;
    }

    private LeaveBalance balance(Employee e, double remaining, double used) {
        LeaveBalance b = new LeaveBalance();
        b.setEmployee(e);
        b.setLeaveType(casualLeave);
        b.setYear(2026);
        b.setRemaining(remaining);
        b.setUsed(used);
        return b;
    }

    private LeaveApplyRequest applyRequest() {
        LeaveApplyRequest req = new LeaveApplyRequest();
        req.setLeaveTypeId(10L);
        req.setStartDate(LocalDate.of(2026, 12, 22));
        req.setEndDate(LocalDate.of(2026, 12, 22));
        req.setIsHalfDay(false);
        req.setReason("Personal work");
        return req;
    }

    private LeaveApprovalRequest approveRequest(Long leaveId, String remarks) {
        LeaveApprovalRequest req = new LeaveApprovalRequest();
        req.setLeaveId(leaveId);
        req.setRemarks(remarks);
        return req;
    }

    private Principal principal(String email) {
        return () -> email;
    }

    private List<LeaveApprovalConfig> twoStageConfigs() {
        LeaveApprovalConfig l1 = new LeaveApprovalConfig();
        l1.setLeaveType(casualLeave);
        l1.setLevel(1);
        l1.setRoleType(ApprovalRoleType.MANAGER);
        l1.setIsActive(true);

        LeaveApprovalConfig l2 = new LeaveApprovalConfig();
        l2.setLeaveType(casualLeave);
        l2.setLevel(2);
        l2.setRoleType(ApprovalRoleType.HR);
        l2.setIsActive(true);

        return List.of(l1, l2);
    }
}
