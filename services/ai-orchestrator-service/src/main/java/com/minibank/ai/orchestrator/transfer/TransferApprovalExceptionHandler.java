package com.minibank.ai.orchestrator.transfer;

import com.minibank.ai.tools.*;
import com.minibank.foundation.ApiError;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestControllerAdvice(assignableTypes=TransferApprovalController.class)
@org.springframework.core.annotation.Order(0)
public class TransferApprovalExceptionHandler {
    @ExceptionHandler(ToolDenied.class)
    public ResponseEntity<ApiError> denied(ToolDenied failure,HttpServletRequest request){return error(403,failure.code(),request);}
    @ExceptionHandler(BankingCallException.class)
    public ResponseEntity<ApiError> banking(BankingCallException failure,HttpServletRequest request){
        int status=switch(failure.status()){case DENIED->403;case NOT_FOUND->404;case INVALID->409;default->503;};
        return error(status,failure.code(),request);
    }
    private ResponseEntity<ApiError> error(int status,String code,HttpServletRequest request){
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(ApiError.of(status,code,"Bank validation is unavailable or denied; inspect the saved transfer action before retrying",request.getRequestURI(),org.slf4j.MDC.get("correlationId"),Map.of()));
    }
}
