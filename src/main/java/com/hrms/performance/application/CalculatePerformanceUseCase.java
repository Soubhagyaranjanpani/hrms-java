package com.hrms.performance.application;

import com.hrms.performance.domain.EmployeeKPI;
import com.hrms.performance.infrastructure.EmployeeKPIRepository;
import com.hrms.task.application.TaskPerformanceService;
import com.hrms.task.dto.TaskPerformanceSummaryDto;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class CalculatePerformanceUseCase {

    private final EmployeeKPIRepository repo;
    private final TaskPerformanceService taskPerformanceService;

    public CalculatePerformanceUseCase(EmployeeKPIRepository repo) {
        this(repo, null);
    }

    @Autowired
    public CalculatePerformanceUseCase(
            EmployeeKPIRepository repo,
            TaskPerformanceService taskPerformanceService) {
        this.repo = repo;
        this.taskPerformanceService = taskPerformanceService;
    }

    public Double execute(Long employeeId) {
        if (employeeId == null) return 0.0;
        List<EmployeeKPI> list = repo.findByEmployee_Id(employeeId);
        if (list != null && !list.isEmpty()) {
            return list.stream()
                    .filter(k -> k != null && k.getTarget() != null && k.getTarget() > 0
                            && k.getAchieved() != null && k.getKpi() != null && k.getKpi().getWeightage() != null)
                    .mapToDouble(k -> (k.getAchieved() / k.getTarget()) * k.getKpi().getWeightage())
                    .sum();
        }
        if (taskPerformanceService != null) {
            TaskPerformanceSummaryDto summary = taskPerformanceService.calculateEmployeeSummary(employeeId, null, null);
            return summary.getCompositeScore() != null ? summary.getCompositeScore() : 0.0;
        }
        return 0.0;
    }
}
