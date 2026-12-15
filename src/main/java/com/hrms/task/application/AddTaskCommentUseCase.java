package com.hrms.task.application;

import com.hrms.employee.domain.Employee;
import com.hrms.employee.infrastructure.EmployeeRepository;
import com.hrms.task.domain.Task;
import com.hrms.task.domain.TaskComment;
import com.hrms.task.infrastructure.TaskCommentRepository;
import com.hrms.task.infrastructure.TaskRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;

@Service
public class AddTaskCommentUseCase {

    private final TaskRepository taskRepo;
    private final EmployeeRepository employeeRepo;
    private final TaskCommentRepository commentRepo;
    private final AccessScopeService accessScope;

    public AddTaskCommentUseCase(
            TaskRepository taskRepo,
            EmployeeRepository employeeRepo,
            TaskCommentRepository commentRepo) {
        this(taskRepo, employeeRepo, commentRepo, null);
    }

    @Autowired
    public AddTaskCommentUseCase(
            TaskRepository taskRepo,
            EmployeeRepository employeeRepo,
            TaskCommentRepository commentRepo,
            AccessScopeService accessScope) {
        this.taskRepo = taskRepo;
        this.employeeRepo = employeeRepo;
        this.commentRepo = commentRepo;
        this.accessScope = accessScope;
    }

    public String execute(Long taskId, String comment, String email) {

        if (comment == null || comment.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Comment cannot be blank");
        }

        Task task = taskRepo.findById(taskId)
                .filter(t -> !Boolean.TRUE.equals(t.getIsDeleted()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found"));

        Employee emp = employeeRepo.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Employee not found"));

        if (accessScope != null) {
            accessScope.assertCanViewTask(emp, task);
        }

        TaskComment c = new TaskComment();
        c.setTask(task);
        c.setCreatedBy(emp);
        c.setComment(comment.trim());
        c.setCreatedAt(LocalDateTime.now());

        commentRepo.save(c);

        return "Comment added";
    }
}