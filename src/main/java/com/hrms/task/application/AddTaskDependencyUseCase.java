package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.task.domain.Task;
import com.hrms.task.domain.TaskDependency;
import com.hrms.task.domain.TaskStatus;
import com.hrms.task.dto.TaskDependencyDto;
import com.hrms.task.infrastructure.TaskDependencyRepository;
import com.hrms.task.infrastructure.TaskRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@Service
public class AddTaskDependencyUseCase {

    private final TaskRepository taskRepo;
    private final TaskDependencyRepository repo;
    private final AccessScopeService scope;

    public AddTaskDependencyUseCase(TaskRepository taskRepo, TaskDependencyRepository repo) {
        this(taskRepo, repo, null);
    }

    @Autowired
    public AddTaskDependencyUseCase(
            TaskRepository taskRepo,
            TaskDependencyRepository repo,
            AccessScopeService scope) {
        this.taskRepo = taskRepo;
        this.repo = repo;
        this.scope = scope;
    }

    @Transactional
    public String execute(Long taskId, Long dependsOnId) {
        addDependency(taskId, dependsOnId, null);
        return "Dependency added";
    }

    @Transactional
    public TaskDependencyDto addDependency(Long taskId, Long dependsOnId, String userEmail) {
        if (taskId == null || dependsOnId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "taskId and dependsOnTaskId are required");
        }
        if (taskId.equals(dependsOnId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A task cannot depend on itself");
        }

        Task task = taskRepo.findActiveById(taskId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found: " + taskId));
        Task dep = taskRepo.findActiveById(dependsOnId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Dependency task not found: " + dependsOnId));

        if (scope != null) {
            Employee actor = scope.currentUser(userEmail);
            scope.assertCanWriteTasks(actor);
            if (!scope.canReviewTask(actor, task)) {
                throw scope.forbidden("You are not allowed to modify dependencies for this task");
            }
        }

        if (repo.existsByTask_IdAndDependsOnTask_Id(taskId, dependsOnId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This dependency already exists");
        }

        // Prevent circular dependency: if dependsOnId already transitively depends on taskId, adding taskId -> dependsOnId creates a cycle
        if (wouldCreateCycle(taskId, dependsOnId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Circular dependency detected: adding this dependency would create a cycle");
        }

        TaskDependency d = new TaskDependency();
        d.setTask(task);
        d.setDependsOnTask(dep);
        TaskDependency saved = repo.save(d);
        return toDto(saved);
    }

    @Transactional(readOnly = true)
    public List<TaskDependencyDto> listDependencies(Long taskId, String userEmail) {
        Task task = taskRepo.findActiveById(taskId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found: " + taskId));
        if (scope != null) {
            Employee viewer = scope.currentUser(userEmail);
            scope.assertCanViewTask(viewer, task);
        }
        return repo.findActiveByTaskId(taskId).stream().map(this::toDto).toList();
    }

    @Transactional
    public void removeDependency(Long taskId, Long dependsOnId, String userEmail) {
        Task task = taskRepo.findActiveById(taskId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found: " + taskId));
        if (scope != null) {
            Employee actor = scope.currentUser(userEmail);
            scope.assertCanWriteTasks(actor);
            if (!scope.canReviewTask(actor, task)) {
                throw scope.forbidden("You are not allowed to modify dependencies for this task");
            }
        }
        TaskDependency dep = repo.findByTask_IdAndDependsOnTask_Id(taskId, dependsOnId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Dependency not found"));
        repo.delete(dep);
    }

    @Transactional(readOnly = true)
    public void assertNoIncompleteBlockingDependencies(Long taskId) {
        if (taskId == null) return;
        List<TaskDependency> deps = repo.findActiveByTaskId(taskId);
        List<String> blockers = new ArrayList<>();
        for (TaskDependency d : deps) {
            Task target = d.getDependsOnTask();
            if (target != null && !Boolean.TRUE.equals(target.getIsDeleted())
                    && target.getStatus() != TaskStatus.COMPLETED
                    && target.getStatus() != TaskStatus.CANCELLED) {
                blockers.add(target.getTaskCode() != null ? target.getTaskCode() : ("#" + target.getId()));
            }
        }
        if (!blockers.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Blocked by incomplete dependency task(s): " + String.join(", ", blockers));
        }
    }

    private boolean wouldCreateCycle(Long sourceTaskId, Long candidateDepId) {
        Set<Long> visited = new HashSet<>();
        Deque<Long> queue = new ArrayDeque<>();
        queue.add(candidateDepId);
        while (!queue.isEmpty()) {
            Long curr = queue.poll();
            if (curr.equals(sourceTaskId)) {
                return true;
            }
            if (!visited.add(curr)) continue;
            for (TaskDependency next : repo.findActiveByTaskId(curr)) {
                if (next.getDependsOnTask() != null && next.getDependsOnTask().getId() != null) {
                    queue.add(next.getDependsOnTask().getId());
                }
            }
        }
        return false;
    }

    private TaskDependencyDto toDto(TaskDependency d) {
        TaskDependencyDto dto = new TaskDependencyDto();
        dto.setId(d.getId());
        dto.setTaskId(d.getTask() != null ? d.getTask().getId() : null);
        Task dep = d.getDependsOnTask();
        if (dep != null) {
            dto.setDependsOnTaskId(dep.getId());
            dto.setDependsOnTaskCode(dep.getTaskCode() != null ? dep.getTaskCode() : String.format("TSK-%04d", dep.getId()));
            dto.setDependsOnTaskTitle(dep.getTitle());
            dto.setDependsOnTaskStatus(dep.getStatus() != null ? dep.getStatus().name() : null);
            dto.setDependsOnApprovedProgress(dep.getApprovedProgress() != null ? dep.getApprovedProgress() : dep.getProgress());
        }
        return dto;
    }
}
