package com.hrms.leave.application;

import com.hrms.employee.domain.Employee;
import com.hrms.leave.domain.LeaveBalance;
import com.hrms.leave.domain.LeavePolicy;
import com.hrms.leave.domain.LeaveType;
import com.hrms.leave.domain.enums.LeaveAllocationMethod;
import com.hrms.leave.infrastructure.LeaveBalanceRepository;
import com.hrms.leave.infrastructure.LeavePolicyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.Year;
import java.time.temporal.ChronoUnit;

@Service
@RequiredArgsConstructor
public class InitializeLeaveBalanceUseCase {

    private final LeavePolicyRepository policyRepository;
    private final LeaveBalanceRepository balanceRepository;

    @Transactional
    public void execute(Employee employee) {
        LocalDate joiningDate = employee.getJoiningDate();
        if (joiningDate == null) {
            return;
        }

        int balanceYear = Math.max(Year.now().getValue(), joiningDate.getYear());

        for (LeavePolicy policy : policyRepository.findByIsActiveTrue()) {
            LeaveType leaveType = policy.getLeaveType();

            if (!Boolean.TRUE.equals(leaveType.getIsActive())) {
                continue;
            }

            if (balanceRepository.findByEmployeeAndLeaveTypeAndYear(
                    employee, leaveType, balanceYear).isPresent()) {
                continue;
            }

            double allocation = calculateOpeningAllocation(
                    policy, leaveType, joiningDate, balanceYear);

            LeaveBalance balance = new LeaveBalance();
            balance.setEmployee(employee);
            balance.setLeaveType(leaveType);
            balance.setYear(balanceYear);
            balance.setTotalAllocated(allocation);
            balance.setUsed(0.0);
            balance.setRemaining(allocation);
            balance.setCarriedForward(0.0);

            balanceRepository.save(balance);
        }
    }

    public double calculateOpeningAllocation(
            LeavePolicy policy,
            LeaveType leaveType,
            LocalDate joiningDate,
            int balanceYear) {

        LeaveAllocationMethod method = policy.getAllocationMethod();
        Integer annualLimit = leaveType.getMaxDaysPerYear();

        if (method == null || annualLimit == null || annualLimit <= 0) {
            return 0.0;
        }

        if (method == LeaveAllocationMethod.FULL_ANNUAL) {
            return annualLimit.doubleValue();
        }

        if (method != LeaveAllocationMethod.PRORATED_FROM_JOINING) {
            return 0.0;
        }

        Year year = Year.of(balanceYear);
        LocalDate startOfYear = year.atDay(1);
        LocalDate endOfYear = year.atMonth(12).atEndOfMonth();

        LocalDate eligibleFrom = (joiningDate != null && joiningDate.isAfter(startOfYear))
                ? joiningDate
                : startOfYear;

        long eligibleDays = ChronoUnit.DAYS.between(eligibleFrom, endOfYear) + 1;

        return BigDecimal.valueOf(annualLimit)
                .multiply(BigDecimal.valueOf(eligibleDays))
                .divide(BigDecimal.valueOf(year.length()), 2, RoundingMode.HALF_UP)
                .doubleValue();
    }
}