package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.task.domain.*;
import com.hrms.task.dto.TaskPageResponse;
import com.hrms.task.dto.TaskResponse;
import com.hrms.task.infrastructure.TaskAssignmentRepository;
import com.hrms.task.infrastructure.TaskRepository;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.*;

@Service
public class GetAllTasksUseCase {

    private static final Map<String, String> ALLOWED_SORT_FIELDS = Map.ofEntries(
            Map.entry("id", "id"),
            Map.entry("taskCode", "taskCode"),
            Map.entry("title", "title"),
            Map.entry("status", "status"),
            Map.entry("priority", "priority"),
            Map.entry("startDate", "startDate"),
            Map.entry("dueDate", "dueDate"),
            Map.entry("progress", "progress"),
            Map.entry("createdAt", "createdAt"),
            Map.entry("updatedAt", "updatedAt")
    );

    private final TaskRepository taskRepo;
    private final CreateTaskUseCase createTaskUseCase;
    private final AccessScopeService scope;
    private final TaskAssignmentRepository assignmentRepo;

    public GetAllTasksUseCase(
            TaskRepository taskRepo,
            CreateTaskUseCase createTaskUseCase,
            AccessScopeService scope) {
        this(taskRepo, createTaskUseCase, scope, null);
    }

    @Autowired
    public GetAllTasksUseCase(
            TaskRepository taskRepo,
            CreateTaskUseCase createTaskUseCase,
            AccessScopeService scope,
            TaskAssignmentRepository assignmentRepo) {
        this.taskRepo = taskRepo;
        this.createTaskUseCase = createTaskUseCase;
        this.scope = scope;
        this.assignmentRepo = assignmentRepo;
    }

    @Transactional(readOnly = true)
    public List<TaskResponse> execute(String email) {
        return execute(email, null, null, null, null, true);
    }

    @Transactional(readOnly = true)
    public List<TaskResponse> execute(String email,
                                      String status,
                                      String priority,
                                      Long assigneeId,
                                      String search,
                                      Boolean includeClosed) {
        Employee viewer = scope.currentUser(email);
        TaskStatus statusFilter = (status != null && !status.isBlank()) ? TaskStatus.fromString(status) : null;
        TaskPriority priorityFilter = (priority != null && !priority.isBlank()) ? TaskPriority.fromString(priority) : null;
        String query = (search != null && !search.isBlank()) ? search.trim().toLowerCase(Locale.ROOT) : null;
        boolean showClosed = !Boolean.FALSE.equals(includeClosed);

        List<Task> filtered = taskRepo.findActiveParentsWithAssociations()
                .stream()
                .filter(t -> scope.canViewTask(viewer, t))
                .filter(t -> showClosed || (t.getStatus() != TaskStatus.COMPLETED && t.getStatus() != TaskStatus.REJECTED))
                .filter(t -> statusFilter == null || t.getStatus() == statusFilter)
                .filter(t -> priorityFilter == null || t.getPriority() == priorityFilter)
                .filter(t -> assigneeId == null
                        || (t.getAssignedTo() != null && assigneeId.equals(t.getAssignedTo().getId())))
                .filter(t -> query == null || matchesSearch(t, query))
                .sorted(Comparator
                        .comparing(Task::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(Task::getId, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
        return createTaskUseCase.mapToResponseBatch(filtered);
    }

    @Transactional(readOnly = true)
    public TaskPageResponse executePaginated(
            String email,
            String status,
            String priority,
            Long assigneeId,
            Long assignedById,
            Long departmentId,
            Long branchId,
            String search,
            Boolean includeClosed,
            Boolean overdue,
            Boolean dueToday,
            Boolean dueThisWeek,
            Boolean unassigned,
            Boolean hasSubtasks,
            Boolean onlySubtasks,
            Boolean includeDeleted,
            LocalDate dueDateFrom,
            LocalDate dueDateTo,
            int page,
            int size,
            String sortParam) {

        Employee viewer = scope.currentUser(email);
        RoleType role = scope.roleOf(viewer);
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));

        Sort sort = parseSort(sortParam);
        Pageable pageable = PageRequest.of(safePage, safeSize, sort);

        List<Long> managerVisibleIds = new ArrayList<>();
        if (role == RoleType.MANAGER) {
            managerVisibleIds.add(viewer.getId());
            scope.directReports(viewer).forEach(e -> managerVisibleIds.add(e.getId()));
        }

        List<Long> sharedTaskIdsForViewer = List.of();
        if (assignmentRepo != null && role == RoleType.EMPLOYEE) {
            sharedTaskIdsForViewer = assignmentRepo.findActiveTaskIdsByAssigneeId(viewer.getId());
        } else if (assignmentRepo != null && role == RoleType.MANAGER && !managerVisibleIds.isEmpty()) {
            sharedTaskIdsForViewer = assignmentRepo.findActiveTaskIdsByAssigneeIds(managerVisibleIds);
        }
        final List<Long> viewerSharedTaskIds = sharedTaskIdsForViewer;

        final List<Long> filteredAssigneeSharedTaskIds =
                (assignmentRepo != null && assigneeId != null)
                        ? assignmentRepo.findActiveTaskIdsByAssigneeId(assigneeId)
                        : List.of();

        Specification<Task> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            // Deleted & Archived vs active
            if (Boolean.TRUE.equals(includeDeleted) && role == RoleType.ADMIN) {
                predicates.add(cb.isTrue(root.get("isDeleted")));
            } else {
                predicates.add(cb.or(cb.isFalse(root.get("isDeleted")), cb.isNull(root.get("isDeleted"))));
                predicates.add(cb.or(cb.isFalse(root.get("isArchived")), cb.isNull(root.get("isArchived"))));
            }

            // Hierarchy filter
            if (Boolean.TRUE.equals(onlySubtasks)) {
                predicates.add(cb.isNotNull(root.get("parentTask")));
            } else if (!Boolean.TRUE.equals(includeDeleted)) {
                // Default task list shows parent tasks unless searching subtasks specifically
                if (!Boolean.FALSE.equals(hasSubtasks)) {
                    predicates.add(cb.isNull(root.get("parentTask")));
                } else {
                    predicates.add(cb.isNull(root.get("parentTask")));
                }
            }

            // Role-based access scope (use LEFT JOIN so unassigned DRAFT tasks created by Manager are never dropped)
            if (role == RoleType.EMPLOYEE) {
                Join<Task, Employee> empScopeJoin = root.join("assignedTo", JoinType.LEFT);
                Predicate direct = cb.equal(empScopeJoin.get("id"), viewer.getId());
                if (!viewerSharedTaskIds.isEmpty()) {
                    predicates.add(cb.or(direct, root.get("id").in(viewerSharedTaskIds)));
                } else {
                    predicates.add(direct);
                }
            } else if (role == RoleType.MANAGER) {
                Join<Task, Employee> empScopeJoin = root.join("assignedTo", JoinType.LEFT);
                Predicate createdByMe = cb.equal(root.get("assignedBy").get("id"), viewer.getId());
                Predicate assignedInTeam = empScopeJoin.get("id").in(managerVisibleIds);
                if (!viewerSharedTaskIds.isEmpty()) {
                    predicates.add(cb.or(createdByMe, assignedInTeam, root.get("id").in(viewerSharedTaskIds)));
                } else {
                    predicates.add(cb.or(createdByMe, assignedInTeam));
                }
            }

            // Status / special pseudo-filters
            if (StringUtils.hasText(status) && !"ALL".equalsIgnoreCase(status)) {
                String st = status.trim().toUpperCase(Locale.ROOT);
                if ("OVERDUE".equals(st)) {
                    predicates.add(cb.isNotNull(root.get("dueDate")));
                    predicates.add(cb.lessThan(root.get("dueDate"), LocalDateTime.now()));
                    predicates.add(cb.not(root.get("status").in(TaskStatus.COMPLETED, TaskStatus.REJECTED, TaskStatus.CANCELLED, TaskStatus.DRAFT)));
                } else if ("PENDING_REVIEW".equals(st)) {
                    predicates.add(root.get("status").in(TaskStatus.IN_REVIEW, TaskStatus.CHANGE_REQUESTED));
                } else {
                    predicates.add(cb.equal(root.get("status"), TaskStatus.fromString(st)));
                }
            } else if (Boolean.FALSE.equals(includeClosed)) {
                predicates.add(cb.not(root.get("status").in(TaskStatus.COMPLETED, TaskStatus.REJECTED, TaskStatus.CANCELLED)));
            }

            if (StringUtils.hasText(priority) && !"ALL".equalsIgnoreCase(priority)) {
                predicates.add(cb.equal(root.get("priority"), TaskPriority.fromString(priority)));
            }

            if (assigneeId != null) {
                Predicate directAssign = cb.equal(root.get("assignedTo").get("id"), assigneeId);
                if (!filteredAssigneeSharedTaskIds.isEmpty()) {
                    predicates.add(cb.or(directAssign, root.get("id").in(filteredAssigneeSharedTaskIds)));
                } else {
                    predicates.add(directAssign);
                }
            }

            if (assignedById != null) {
                predicates.add(cb.equal(root.get("assignedBy").get("id"), assignedById));
            }

            if (departmentId != null) {
                predicates.add(cb.equal(root.get("department").get("id"), departmentId));
            }

            if (branchId != null) {
                predicates.add(cb.equal(root.get("branch").get("id"), branchId));
            }

            if (Boolean.TRUE.equals(unassigned)) {
                predicates.add(cb.isNull(root.get("assignedTo")));
            }

            if (Boolean.TRUE.equals(overdue)) {
                predicates.add(cb.isNotNull(root.get("dueDate")));
                predicates.add(cb.lessThan(root.get("dueDate"), LocalDateTime.now()));
                predicates.add(cb.not(root.get("status").in(TaskStatus.COMPLETED, TaskStatus.REJECTED, TaskStatus.CANCELLED, TaskStatus.DRAFT)));
            }

            if (Boolean.TRUE.equals(dueToday)) {
                LocalDate today = LocalDate.now();
                predicates.add(cb.between(root.get("dueDate"),
                        today.atStartOfDay(), today.atTime(23, 59, 59)));
            }

            if (Boolean.TRUE.equals(dueThisWeek)) {
                LocalDate today = LocalDate.now();
                LocalDate endOfWeek = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY));
                predicates.add(cb.between(root.get("dueDate"),
                        today.atStartOfDay(), endOfWeek.atTime(23, 59, 59)));
            }

            if (dueDateFrom != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("dueDate"), dueDateFrom.atStartOfDay()));
            }
            if (dueDateTo != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("dueDate"), dueDateTo.atTime(23, 59, 59)));
            }

            if (Boolean.TRUE.equals(hasSubtasks)) {
                Subquery<Long> sub = query.subquery(Long.class);
                Root<Task> subRoot = sub.from(Task.class);
                sub.select(cb.literal(1L));
                sub.where(
                        cb.equal(subRoot.get("parentTask").get("id"), root.get("id")),
                        cb.or(cb.isFalse(subRoot.get("isDeleted")), cb.isNull(subRoot.get("isDeleted")))
                );
                predicates.add(cb.exists(sub));
            }

            if (StringUtils.hasText(search)) {
                String pattern = "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
                Join<Task, Employee> empJoin = root.join("assignedTo", JoinType.LEFT);
                predicates.add(cb.or(
                        cb.like(cb.lower(cb.coalesce(root.get("title"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("taskCode"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("description"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("tags"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(empJoin.get("firstName"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(empJoin.get("lastName"), "")), pattern)
                ));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Page<Task> resultPage = taskRepo.findAll(spec, pageable);
        List<Task> orderedTasks = resultPage.getContent();
        if (!orderedTasks.isEmpty()) {
            List<Long> pageIds = orderedTasks.stream().map(Task::getId).toList();
            Map<Long, Task> hydratedById = new HashMap<>();
            taskRepo.findAllWithAssociationsByIdIn(pageIds).forEach(t -> hydratedById.put(t.getId(), t));
            orderedTasks = pageIds.stream()
                    .map(hydratedById::get)
                    .filter(Objects::nonNull)
                    .toList();
        }
        List<TaskResponse> content = createTaskUseCase.mapToResponseBatch(orderedTasks);

        return new TaskPageResponse(
                content,
                resultPage.getNumber(),
                resultPage.getSize(),
                resultPage.getTotalElements(),
                resultPage.getTotalPages(),
                resultPage.isFirst(),
                resultPage.isLast()
        );
    }

    private Sort parseSort(String sortParam) {
        if (!StringUtils.hasText(sortParam)) {
            return Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
        }
        String[] parts = sortParam.split(",");
        String field = parts[0].trim();
        String mapped = ALLOWED_SORT_FIELDS.get(field);
        if (mapped == null) {
            throw scope.badRequest("Invalid sort field: " + field
                    + ". Allowed: " + ALLOWED_SORT_FIELDS.keySet());
        }
        Sort.Direction dir = (parts.length > 1 && "asc".equalsIgnoreCase(parts[1].trim()))
                ? Sort.Direction.ASC
                : Sort.Direction.DESC;
        return Sort.by(new Sort.Order(dir, mapped), Sort.Order.desc("id"));
    }

    private boolean matchesSearch(Task t, String query) {
        if (containsIgnoreCase(t.getTitle(), query)
                || containsIgnoreCase(t.getTaskCode(), query)
                || containsIgnoreCase(t.getDescription(), query)
                || containsIgnoreCase(t.getTags(), query)) {
            return true;
        }
        return t.getAssignedTo() != null && containsIgnoreCase(t.getAssignedTo().getFullName(), query);
    }

    private boolean containsIgnoreCase(String value, String query) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(query);
    }
}
