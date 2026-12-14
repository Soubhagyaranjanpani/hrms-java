package com.hrms.leave.application;

import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.Leave;
import com.hrms.leave.dto.LeaveResponse;
import com.hrms.leave.infrastructure.LeaveRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.List;

@Service
@RequiredArgsConstructor
public class GetMyLeavesUseCase {

    private final EmployeeRepository employeeRepo;
    private final LeaveRepository leaveRepo;
    private final LeaveResponseMapper mapper;

    @Transactional(readOnly = true)
    public List<LeaveResponse> execute(Principal principal) {
        if (principal == null || principal.getName() == null || principal.getName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }

        Employee emp = employeeRepo.findByEmail(principal.getName())
                .filter(e -> !Boolean.TRUE.equals(e.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

        List<Leave> leaves = leaveRepo.findByEmployeeIdAndIsDeletedFalseOrderByCreatedAtDescIdDesc(emp.getId());
        return mapper.toResponseList(leaves, emp);
    }
}
