package com.hrms.attendance.api;

import com.hrms.common.dto.response.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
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
import org.springframework.web.server.ResponseStatusException;

import java.util.NoSuchElementException;
import java.util.stream.Collectors;

/**
 * Attendance-module scoped exception handler returning sanitized ApiResponse payloads
 * without exposing stack traces or sensitive internal details.
 */
@Slf4j
@RestControllerAdvice(assignableTypes = {
        AttendanceController.class,
        AttendancePolicyController.class,
        ShiftController.class
})
public class AttendanceExceptionHandler {

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiResponse<Object>> handleResponseStatus(
            ResponseStatusException ex,
            HttpServletRequest request) {
        int status = ex.getStatusCode().value();
        String message = ex.getReason() != null ? ex.getReason() : "Request could not be processed";
        log.warn("[ATTENDANCE] {} {} -> {} {}", request.getMethod(), request.getRequestURI(), status, message);
        return buildResponse(status, message);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse<Object>> handleIllegalArgument(
            IllegalArgumentException ex,
            HttpServletRequest request) {
        log.warn("[ATTENDANCE] {} {} -> 400 {}", request.getMethod(), request.getRequestURI(), ex.getMessage());
        return buildResponse(HttpStatus.BAD_REQUEST.value(), ex.getMessage());
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ApiResponse<Object>> handleIllegalState(
            IllegalStateException ex,
            HttpServletRequest request) {
        log.warn("[ATTENDANCE] {} {} -> 409 {}", request.getMethod(), request.getRequestURI(), ex.getMessage());
        return buildResponse(HttpStatus.CONFLICT.value(), ex.getMessage());
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<ApiResponse<Object>> handleNotFound(
            NoSuchElementException ex,
            HttpServletRequest request) {
        log.warn("[ATTENDANCE] {} {} -> 404 {}", request.getMethod(), request.getRequestURI(), ex.getMessage());
        return buildResponse(HttpStatus.NOT_FOUND.value(), ex.getMessage());
    }

    @ExceptionHandler({
            DataIntegrityViolationException.class,
            PessimisticLockingFailureException.class,
            CannotAcquireLockException.class,
            UnexpectedRollbackException.class
    })
    public ResponseEntity<ApiResponse<Object>> handleConflict(
            Exception ex,
            HttpServletRequest request) {
        log.warn("[ATTENDANCE] {} {} -> 409 concurrent/data conflict: {}",
                request.getMethod(), request.getRequestURI(), ex.getClass().getSimpleName());
        return buildResponse(HttpStatus.CONFLICT.value(), "Concurrent or duplicate attendance record conflict");
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Object>> handleValidation(
            MethodArgumentNotValidException ex,
            HttpServletRequest request) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(err -> err.getField() + ": " + err.getDefaultMessage())
                .collect(Collectors.joining("; "));
        log.warn("[ATTENDANCE] {} {} -> 400 validation failed: {}", request.getMethod(), request.getRequestURI(), message);
        return buildResponse(HttpStatus.BAD_REQUEST.value(), message);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Object>> handleUnreadable(
            HttpMessageNotReadableException ex,
            HttpServletRequest request) {
        log.warn("[ATTENDANCE] {} {} -> 400 unreadable body", request.getMethod(), request.getRequestURI());
        return buildResponse(HttpStatus.BAD_REQUEST.value(), "Malformed or missing request body");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Object>> handleTypeMismatch(
            MethodArgumentTypeMismatchException ex,
            HttpServletRequest request) {
        String message = "Invalid value for parameter '" + ex.getName() + "'";
        log.warn("[ATTENDANCE] {} {} -> 400 {}", request.getMethod(), request.getRequestURI(), message);
        return buildResponse(HttpStatus.BAD_REQUEST.value(), message);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResponse<Object>> handleMissingParam(
            MissingServletRequestParameterException ex,
            HttpServletRequest request) {
        String message = "Required parameter '" + ex.getParameterName() + "' is missing";
        log.warn("[ATTENDANCE] {} {} -> 400 {}", request.getMethod(), request.getRequestURI(), message);
        return buildResponse(HttpStatus.BAD_REQUEST.value(), message);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Object>> handleAccessDenied(
            AccessDeniedException ex,
            HttpServletRequest request) {
        log.warn("[ATTENDANCE] {} {} -> 403 access denied", request.getMethod(), request.getRequestURI());
        return buildResponse(HttpStatus.FORBIDDEN.value(), "You do not have permission to perform this action");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Object>> handleUnexpected(
            Exception ex,
            HttpServletRequest request) {
        log.error("[ATTENDANCE] {} {} -> 500 {}", request.getMethod(), request.getRequestURI(), ex.getMessage(), ex);
        return buildResponse(HttpStatus.INTERNAL_SERVER_ERROR.value(),
                "Unable to process attendance request");
    }

    private static ResponseEntity<ApiResponse<Object>> buildResponse(int status, String message) {
        ApiResponse<Object> body = new ApiResponse<>();
        body.setStatus(status);
        body.setStatuss("FAILURE");
        body.setMessage(message);
        return ResponseEntity.status(status).body(body);
    }
}
