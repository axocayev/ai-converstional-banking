package com.minibank.account;

import com.minibank.foundation.ApiError;
import com.minibank.foundation.CorrelationFilter;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.core.annotation.Order;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice @Order(-10)
public class AccountExceptionHandler {
    @ExceptionHandler(PessimisticLockingFailureException.class)
    ResponseEntity<ApiError> retry(Exception ex, HttpServletRequest request) {
        return ResponseEntity.status(503).body(ApiError.of(503,"POSTING_RETRYABLE","Posting is busy; retry with the same operation ID and idempotency key",
                request.getRequestURI(),(String)request.getAttribute(CorrelationFilter.HEADER),Map.of()));
    }
}
