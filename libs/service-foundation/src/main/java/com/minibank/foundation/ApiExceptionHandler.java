package com.minibank.foundation;

import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(ApiProblem.class)
    ResponseEntity<ApiError> problem(ApiProblem ex, HttpServletRequest req) {
        return error(ex.status(), ex.code(), ex.getMessage(), req, Map.of());
    }
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> validation(MethodArgumentNotValidException ex, HttpServletRequest req) {
        var fields = new LinkedHashMap<String, String>();
        ex.getBindingResult().getFieldErrors().forEach(e -> fields.putIfAbsent(e.getField(), e.getDefaultMessage()));
        ex.getBindingResult().getGlobalErrors().forEach(e -> fields.putIfAbsent("_request", e.getDefaultMessage()));
        return error(400, "VALIDATION_FAILED", "Request validation failed", req, fields);
    }
    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ApiError> malformed(Exception ex, HttpServletRequest req) {
        return error(400, "INVALID_REQUEST", "Malformed request", req, Map.of());
    }
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ApiError> status(ResponseStatusException ex, HttpServletRequest req) {
        return error(ex.getStatusCode().value(), "REQUEST_REJECTED", ex.getReason(), req, Map.of());
    }
    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ApiError> missing(Exception ex, HttpServletRequest req) {
        return error(404, "NOT_FOUND", "Resource not found", req, Map.of());
    }
    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    ResponseEntity<ApiError> forbidden(Exception ex, HttpServletRequest req) {
        return error(403, "FORBIDDEN", "Access denied", req, Map.of());
    }
    @ExceptionHandler(org.springframework.dao.OptimisticLockingFailureException.class)
    ResponseEntity<ApiError> concurrentChange(Exception ex, HttpServletRequest req) {
        return error(409, "CONFLICT", "Resource changed; reload before retrying", req, Map.of());
    }
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ApiError> conflict(Exception ex, HttpServletRequest req) {
        return error(409, "CONFLICT", "Resource conflicts with existing data", req, Map.of());
    }
    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> unexpected(Exception ex, HttpServletRequest req) {
        if (ex instanceof org.springframework.web.ErrorResponse frameworkError) {
            int status = frameworkError.getStatusCode().value();
            return error(status, "REQUEST_REJECTED", "Request could not be processed", req, Map.of());
        }
        LoggerFactory.getLogger(getClass()).error("Unhandled request failure", ex);
        return error(500, "INTERNAL_ERROR", "An unexpected error occurred", req, Map.of());
    }
    private ResponseEntity<ApiError> error(int status, String code, String message,
                                           HttpServletRequest req, Map<String, String> fields) {
        return ResponseEntity.status(status).headers(h -> { if (status == 401) h.set("WWW-Authenticate", "Bearer"); }).body(ApiError.of(status, code, message,
                req.getRequestURI(), (String) req.getAttribute(CorrelationFilter.HEADER), fields));
    }
}
