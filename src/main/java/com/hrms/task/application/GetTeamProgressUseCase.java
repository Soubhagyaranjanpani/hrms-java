package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.task.domain.TaskSubmission;
import com.hrms.task.dto.EmployeeProgressResponse;
import com.hrms.task.dto.EmployeeTaskStatsResponse;
import com.hrms.task.infrastructure.TaskRepository;
import com.hrms.task.infrastructure.TaskSubmissionRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Progress of every employee the viewer is allowed to see.
 *   MANAGER   -> own direct reports only
 *   ADMIN/HR  -> everyone (optionally one department)
 *   EMPLOYEE  -> only himself
 */
@Service
public class GetTeamProgressUseCase {

    private final AccessScopeService scope;
    private final TaskSubmissionRepository submissionRepo;
    private final GetEmployeeProgressUseCase progressUseCase;
    private final TaskRepository taskRepo;

    public GetTeamProgressUseCase(
            AccessScopeService scope,
            TaskSubmissionRepository submissionRepo,
            GetEmployeeProgressUseCase progressUseCase) {
        this(scope, submissionRepo, progressUseCase, null);
    }

    @Autowired
    public GetTeamProgressUseCase(
            AccessScopeService scope,
            TaskSubmissionRepository submissionRepo,
            GetEmployeeProgressUseCase progressUseCase,
            TaskRepository taskRepo) {
        this.scope = scope;
        this.submissionRepo = submissionRepo;
        this.progressUseCase = progressUseCase;
        this.taskRepo = taskRepo;
    }

    @Transactional(readOnly = true)
    public List<EmployeeProgressResponse> execute(String viewerEmail, Long departmentId,
                                                  LocalDate from, LocalDate to) {
        Employee viewer = scope.currentUser(viewerEmail);
        LocalDate[] range = GetEmployeeProgressUseCase.normalizeRange(from, to);

        List<Employee> people = scope.visibleEmployees(viewer).stream()
                .filter(e -> departmentId == null
                        || (e.getDepartment() != null && departmentId.equals(e.getDepartment().getId())))
                .toList();
        if (people.isEmpty()) return List.of();

        List<Long> ids = people.stream().map(Employee::getId).toList();
        Map<Long, List<TaskSubmission>> subsByEmp = submissionRepo
                .findActiveBySubmittedByIdInAndSubmissionDateBetween(ids, range[0], range[1])
                .stream()
                .filter(s -> s.getSubmittedBy() != null)
                .collect(Collectors.groupingBy(s -> s.getSubmittedBy().getId()));

        Map<Long, EmployeeTaskStatsResponse> statsByEmp = new HashMap<>();
        if (taskRepo != null) {
            for (Object[] row : taskRepo.aggregateTaskStatsByEmployeeIds(ids)) {
                if (row == null || row.length < 6 || row[0] == null) continue;
                Long empId = ((Number) row[0]).longValue();
                EmployeeTaskStatsResponse st = new EmployeeTaskStatsResponse();
                st.setEmployeeId(empId);
                st.setTotalAssigned(row[1] != null ? ((Number) row[1]).longValue() : 0L);
                st.setPendingApproval(row[2] != null ? ((Number) row[2]).longValue() : 0L);
                st.setInProgress(row[3] != null ? ((Number) row[3]).longValue() : 0L);
                st.setCompleted(row[4] != null ? ((Number) row[4]).longValue() : 0L);
                st.setOverdue(row[5] != null ? ((Number) row[5]).longValue() : 0L);
                statsByEmp.put(empId, st);
            }
        }

        return people.stream()
                .map(e -> {
                    EmployeeTaskStatsResponse pre = statsByEmp.get(e.getId());
                    if (pre != null) {
                        pre.setEmployeeName(e.getFirstName() + " " + e.getLastName());
                    } else if (taskRepo != null) {
                        pre = new EmployeeTaskStatsResponse();
                        pre.setEmployeeId(e.getId());
                        pre.setEmployeeName(e.getFirstName() + " " + e.getLastName());
                        pre.setTotalAssigned(0L);
                        pre.setPendingApproval(0L);
                        pre.setInProgress(0L);
                        pre.setCompleted(0L);
                        pre.setOverdue(0L);
                    }
                    return progressUseCase.build(
                            e,
                            subsByEmp.getOrDefault(e.getId(), List.of()),
                            range[0],
                            range[1],
                            pre
                    );
                })
                .toList();
    }
}
