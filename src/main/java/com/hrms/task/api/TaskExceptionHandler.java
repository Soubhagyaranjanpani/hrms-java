package com.hrms.task.api;

import com.hrms.common.dto.response.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.server.ResponseStatusException;

import java.util.NoSuchElementException;
import java.util.stream.Collectors;

@Slf4j
@RestControllerAdvice(basePackages = "com.hrms.task.api")
public class TaskExceptionHandler {

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiResponse<Object>> handleResponseStatus(
            ResponseStatusException ex, HttpServletRequest request) {
        int status = ex.getStatusCode().value();
        String message = ex.getReason() != null ? ex.getReason() : "Request could not be processed";
        log.warn("[TASK] {} {} -> {} {}", request.getMethod(), request.getRequestURI(), status, message);
        return build(status, message);
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ApiResponse<Object>> handleOptimisticLock(
            OptimisticLockingFailureException ex, HttpServletRequest request) {
        log.warn("[TASK] {} {} -> 409 optimistic lock conflict", request.getMethod(), request.getRequestURI());
        return build(HttpStatus.CONFLICT.value(),
                "This task was updated by another user. Refresh to continue.");
    }

    @ExceptionHandler({
            DataIntegrityViolationException.class,
            IncorrectResultSizeDataAccessException.class,
            PessimisticLockingFailureException.class,
            CannotAcquireLockException.class,
            UnexpectedRollbackException.class,
            IllegalStateException.class
    })
    public ResponseEntity<ApiResponse<Object>> handleConflict(
            Exception ex, HttpServletRequest request) {
        log.warn("[TASK] {} {} -> 409 conflict: {}", request.getMethod(), request.getRequestURI(), ex.getMessage());
        String msg = ex instanceof IllegalStateException && ex.getMessage() != null
                ? ex.getMessage()
                : "Conflict while saving task changes. Please refresh and try again.";
        return build(HttpStatus.CONFLICT.value(), msg);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse<Object>> handleIllegalArg(
            IllegalArgumentException ex, HttpServletRequest request) {
        log.warn("[TASK] {} {} -> 400 {}", request.getMethod(), request.getRequestURI(), ex.getMessage());
        return build(HttpStatus.BAD_REQUEST.value(), ex.getMessage());
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<ApiResponse<Object>> handleNotFound(
            NoSuchElementException ex, HttpServletRequest request) {
        return build(HttpStatus.NOT_FOUND.value(),
                ex.getMessage() != null ? ex.getMessage() : "Requested task resource was not found");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Object>> handleValidation(MethodArgumentNotValidException ex) {
        String msg = ex.getBindingResult().getFieldErrors().stream()
                .map(err -> err.getField() + ": " + err.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return build(HttpStatus.BAD_REQUEST.value(), msg.isBlank() ? "Invalid request data" : msg);
    }

    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class
    })
    public ResponseEntity<ApiResponse<Object>> handleBadInput(Exception ex) {
        return build(HttpStatus.BAD_REQUEST.value(), "Invalid request format or parameter");
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiResponse<Object>> handleMaxSize(MaxUploadSizeExceededException ex) {
        return build(HttpStatus.BAD_REQUEST.value(), "Uploaded file exceeds maximum allowed size");
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Object>> handleAccessDenied(AccessDeniedException ex) {
        return build(HttpStatus.FORBIDDEN.value(), "You do not have permission to perform this action.");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Object>> handleGeneric(Exception ex, HttpServletRequest request) {
        log.error("[TASK] {} {} -> 500 unexpected error ({}): {}",
                request.getMethod(), request.getRequestURI(), ex.getClass().getSimpleName(), ex.getMessage(), ex);
        String detail = ex.getMessage();
        String msg = (detail != null && !detail.isBlank() && detail.length() < 160 && !detail.toLowerCase().contains("sql") && !detail.toLowerCase().contains("jdbc"))
                ? "Unable to process task request: " + detail
                : "An unexpected error occurred while processing the task request (" + ex.getClass().getSimpleName() + ").";
        return build(HttpStatus.INTERNAL_SERVER_ERROR.value(), msg);
    }

    private ResponseEntity<ApiResponse<Object>> build(int status, String message) {
        ApiResponse<Object> body = new ApiResponse<>();
        body.setStatus(status);
        body.setMessage(message);
        return ResponseEntity.status(status).body(body);
    }
}
