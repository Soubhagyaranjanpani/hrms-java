package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.master.domain.Branch;
import com.hrms.master.domain.Department;
import com.hrms.task.domain.Task;
import com.hrms.task.domain.TaskStatus;
import com.hrms.task.dto.BulkTaskCreateRequest;
import com.hrms.task.dto.BulkTaskResponse;
import com.hrms.task.dto.TaskCreateRequest;
import com.hrms.task.dto.TaskResponse;
import com.hrms.task.infrastructure.TaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.*;

@Service
@RequiredArgsConstructor
public class BulkCreateTasksUseCase {

    private final TaskRepository taskRepo;
    private final AccessScopeService accessScope;
    private final CreateTaskUseCase createTaskUseCase;
    private final TaskLeaveOverlapValidator leaveOverlapValidator;

    @Transactional
    public BulkTaskResponse execute(BulkTaskCreateRequest req, String userEmail) {
        if (req == null || req.getTasks() == null || req.getTasks().isEmpty()) {
            throw accessScope.badRequest("At least one task is required");
        }

        Employee actor = accessScope.currentUser(userEmail);
        accessScope.assertCanWriteTasks(actor);

        boolean saveAsDraft = Boolean.TRUE.equals(req.getSaveAsDraft());
        boolean skipOnLeaveOverlap = Boolean.TRUE.equals(req.getSkipOnLeaveOverlap());
        boolean useAssigneeDepartment = !Boolean.FALSE.equals(req.getUseAssigneeDepartment());

        List<Long> sharedAssigneeIds = deduplicateIds(req.getAssigneeIds());
        Map<Long, Employee> assigneeCache = new HashMap<>();

        List<Task> tasksToSave = new ArrayList<>();
        List<List<Employee>> taskAssigneesList = new ArrayList<>();
        List<BulkTaskResponse.BulkTaskFailure> skipped = new ArrayList<>();
        int totalRequested = 0;

        for (TaskCreateRequest item : req.getTasks()) {
            boolean itemAsDraft = saveAsDraft || (item != null && "DRAFT".equalsIgnoreCase(item.getStatus()));
            createTaskUseCase.validateBasicFields(item, itemAsDraft);
            List<Long> targetAssigneeIds = resolveTargetAssignees(item, sharedAssigneeIds);

            if (targetAssigneeIds.isEmpty()) {
                if (!itemAsDraft) {
                    throw accessScope.badRequest("At least one assignee is required for task: " + item.getTitle());
                }
                totalRequested++;
                Department dept = createTaskUseCase.resolveDepartment(item.getDepartmentId(), actor, false, true);
                Branch branch = createTaskUseCase.resolveBranch(item.getBranchId(), dept, actor, true);
                Task parent = createTaskUseCase.resolveParentTask(item.getParentTaskId(), branch, actor);
                tasksToSave.add(createTaskUseCase.buildTaskEntity(
                        item, null, actor, dept, branch, parent, TaskStatus.DRAFT));
                taskAssigneesList.add(List.of());
                continue;
            }

            if ("SHARED".equalsIgnoreCase(item.getAssignmentMode()) && targetAssigneeIds.size() > 1) {
                totalRequested++;
                Task parent = createTaskUseCase.resolveParentTask(item.getParentTaskId(), null, actor);
                List<Employee> sharedTeam = new ArrayList<>();
                for (Long assigneeId : targetAssigneeIds) {
                    Employee assignee = resolveValidatedAssignee(assigneeId, actor, parent, assigneeCache);
                    accessScope.validateJoiningDate(assignee, item.getStartDate(), item.getDueDate());
                    if (leaveOverlapValidator != null && leaveOverlapValidator.shouldSkipForLeaveOverlap(
                            assignee, item.getTitle(), item.getStartDate(), item.getDueDate(),
                            skipOnLeaveOverlap, skipped)) {
                        continue;
                    }
                    sharedTeam.add(assignee);
                }
                if (sharedTeam.isEmpty()) continue;
                Employee primary = sharedTeam.get(0);
                Department dept = createTaskUseCase.resolveDepartment(
                        item.getDepartmentId(), primary, useAssigneeDepartment, true);
                Branch branch = resolveAssigneeBranch(item, dept, primary, useAssigneeDepartment);
                parent = createTaskUseCase.resolveParentTask(item.getParentTaskId(), branch, actor);
                TaskStatus initialStatus = itemAsDraft ? TaskStatus.DRAFT : TaskStatus.PENDING_APPROVAL;
                tasksToSave.add(createTaskUseCase.buildTaskEntity(
                        item, primary, actor, dept, branch, parent, initialStatus));
                taskAssigneesList.add(sharedTeam);
                continue;
            }

            for (Long assigneeId : targetAssigneeIds) {
                totalRequested++;
                Task preParent = createTaskUseCase.resolveParentTask(item.getParentTaskId(), null, actor);
                Employee assignee = resolveValidatedAssignee(assigneeId, actor, preParent, assigneeCache);
                accessScope.validateJoiningDate(assignee, item.getStartDate(), item.getDueDate());

                if (leaveOverlapValidator != null && leaveOverlapValidator.shouldSkipForLeaveOverlap(
                        assignee, item.getTitle(), item.getStartDate(), item.getDueDate(),
                        skipOnLeaveOverlap, skipped)) {
                    continue;
                }

                Department dept = createTaskUseCase.resolveDepartment(
                        item.getDepartmentId(), assignee, useAssigneeDepartment, true);
                Branch branch = resolveAssigneeBranch(item, dept, assignee, useAssigneeDepartment);

                if (!useAssigneeDepartment && dept != null) {
                    if (dept.getBranch() != null && branch != null && !dept.getBranch().getId().equals(branch.getId())) {
                        throw accessScope.badRequest("Department " + dept.getName()
                                + " does not belong to branch " + branch.getName());
                    }
                    if (assignee.getDepartment() != null
                            && !assignee.getDepartment().getId().equals(dept.getId())) {
                        throw accessScope.badRequest("Selected employee " + assignee.getFullName()
                                + " does not belong to department " + dept.getName());
                    }
                }

                Task parent = createTaskUseCase.resolveParentTask(item.getParentTaskId(), branch, actor);
                TaskStatus initialStatus = itemAsDraft ? TaskStatus.DRAFT : TaskStatus.PENDING_APPROVAL;
                tasksToSave.add(createTaskUseCase.buildTaskEntity(
                        item, assignee, actor, dept, branch, parent, initialStatus));
                taskAssigneesList.add(List.of(assignee));
            }
        }

        List<Task> savedTasks = taskRepo.saveAll(tasksToSave);
        boolean codeUpdated = false;
        for (int i = 0; i < savedTasks.size(); i++) {
            Task saved = savedTasks.get(i);
            if (saved.getId() != null && !StringUtils.hasText(saved.getTaskCode())) {
                saved.setTaskCode(String.format("TSK-%04d", saved.getId()));
                codeUpdated = true;
            }
        }
        if (codeUpdated) {
            savedTasks = taskRepo.saveAll(savedTasks);
        }

        for (int i = 0; i < savedTasks.size(); i++) {
            createTaskUseCase.logAndSyncAfterCreate(savedTasks.get(i), taskAssigneesList.get(i), actor);
        }

        List<TaskResponse> createdResponses = savedTasks.stream()
                .map(createTaskUseCase::mapToResponse)
                .toList();

        return new BulkTaskResponse(
                totalRequested,
                createdResponses.size(),
                skipped.size(),
                createdResponses,
                skipped
        );
    }

    private Branch resolveAssigneeBranch(TaskCreateRequest item,
                                         Department dept,
                                         Employee assignee,
                                         boolean useAssigneeDepartment) {
        if (useAssigneeDepartment) {
            if (assignee.getBranch() != null) {
                return assignee.getBranch();
            }
            if (dept != null && dept.getBranch() != null) {
                return dept.getBranch();
            }
        }
        return createTaskUseCase.resolveBranch(item.getBranchId(), dept, assignee, true);
    }

    private List<Long> resolveTargetAssignees(TaskCreateRequest item, List<Long> sharedAssigneeIds) {
        if (item.getAssignedToIds() != null && !item.getAssignedToIds().isEmpty()) {
            return deduplicateIds(item.getAssignedToIds());
        }
        if (item.getAssignedToId() != null) {
            return List.of(item.getAssignedToId());
        }
        return sharedAssigneeIds;
    }

    private List<Long> deduplicateIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        return ids.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }

    private Employee resolveValidatedAssignee(Long assigneeId,
                                              Employee actor,
                                              Task parentTask,
                                              Map<Long, Employee> cache) {
        Employee emp = cache.get(assigneeId);
        if (emp == null) {
            emp = accessScope.resolveAssignableEmployee(assigneeId, actor, parentTask);
            cache.put(assigneeId, emp);
        } else {
            accessScope.assertCanAssign(actor, emp, parentTask);
        }
        return emp;
    }
}
