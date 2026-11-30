package com.minibank.customer;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import com.minibank.foundation.ApiError;
import com.minibank.foundation.CorrelationFilter;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice
@Order(-10)
public class CustomerExceptionHandler {
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ApiError> conflict(DataIntegrityViolationException ex, HttpServletRequest request) {
        String detail = ex.getMostSpecificCause().getMessage();
        CustomerProblem problem = detail != null && detail.toLowerCase(java.util.Locale.ROOT).contains("uk_customers_email")
                ? CustomerProblem.emailInUse() : CustomerProblem.exists();
        return response(problem, request);
    }
    @ExceptionHandler(OptimisticLockingFailureException.class)
    ResponseEntity<ApiError> stale(Exception ex, HttpServletRequest request) { return response(CustomerProblem.stale(), request); }
    private ResponseEntity<ApiError> response(CustomerProblem problem, HttpServletRequest request) {
        return ResponseEntity.status(problem.status()).body(ApiError.of(problem.status(), problem.code(), problem.getMessage(),
                request.getRequestURI(), (String) request.getAttribute(CorrelationFilter.HEADER), Map.of()));
    }
}
