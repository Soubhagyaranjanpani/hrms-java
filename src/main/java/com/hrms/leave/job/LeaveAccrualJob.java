package com.hrms.leave.job;

import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.leave.domain.LeaveBalance;
import com.hrms.leave.domain.LeavePolicy;
import com.hrms.leave.infrastructure.LeaveBalanceRepository;
import com.hrms.leave.infrastructure.LeavePolicyRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

@Component
@RequiredArgsConstructor
@Slf4j
public class LeaveAccrualJob {

    private final LeaveBalanceRepository balanceRepo;
    private final LeavePolicyRepository policyRepo;
    private final EmployeeRepository employeeRepo;

    @Scheduled(cron = "${leave.accrual.cron}")
    @Transactional
    public void accrueLeaves() {

        LocalDate today = LocalDate.now();

        log.info("Starting Leave Accrual Job for {}", today);

        List<LeavePolicy> policies = policyRepo.findByIsActiveTrue();
        List<Employee> employees = employeeRepo.findByIsActiveTrueAndIsDeletedFalse();

        for (LeavePolicy policy : policies) {

            if (policy == null
                    || policy.getLeaveType() == null
                    || !Boolean.TRUE.equals(policy.getAccrualEnabled())
                    || policy.getAccrualPerMonth() == null
                    || policy.getAccrualPerMonth() <= 0) {
                continue;
            }

            for (Employee emp : employees) {
                if (emp == null || Boolean.TRUE.equals(emp.getIsRetirement())) {
                    continue;
                }
                if (emp.getJoiningDate() != null && emp.getJoiningDate().isAfter(today)) {
                    continue;
                }

                LeaveBalance balance = balanceRepo
                        .findByEmployeeAndLeaveTypeAndYear(emp, policy.getLeaveType(), today.getYear())
                        .orElseGet(() -> {
                            LeaveBalance b = new LeaveBalance();
                            b.setEmployee(emp);
                            b.setLeaveType(policy.getLeaveType());
                            b.setYear(today.getYear());
                            b.setTotalAllocated(0.0);
                            b.setUsed(0.0);
                            b.setRemaining(0.0);
                            return b;
                        });

                if (balance.getLastAccrualDate() != null &&
                        balance.getLastAccrualDate().getMonth() == today.getMonth() &&
                        balance.getLastAccrualDate().getYear() == today.getYear()) {
                    continue;
                }

                double increment = policy.getAccrualPerMonth();
                double currentTotal = balance.getTotalAllocated() != null ? balance.getTotalAllocated() : 0.0;
                double currentRem = balance.getRemaining() != null ? balance.getRemaining() : 0.0;
                Integer maxObj = policy.getLeaveType().getMaxDaysPerYear();
                if (maxObj != null && maxObj > 0) {
                    double newTotal = currentTotal + increment;
                    if (newTotal > maxObj) {
                        increment = maxObj - currentTotal;
                        if (increment <= 0) continue;
                    }
                }

                balance.setTotalAllocated(currentTotal + increment);
                balance.setRemaining(currentRem + increment);
                balance.setLastAccrualDate(today);

                balanceRepo.save(balance);
            }
        }

        log.info("Leave Accrual Job completed");
    }
}
