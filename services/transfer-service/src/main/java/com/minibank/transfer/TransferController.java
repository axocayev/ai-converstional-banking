package com.minibank.transfer;

import jakarta.validation.Valid;
import java.net.URI;
import java.util.*;
import com.minibank.foundation.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/v1/transfers")
public class TransferController {
    private final TransferService transfers;
    public TransferController(TransferService transfers) { this.transfers=transfers; }
    @GetMapping("/staff") public org.springframework.data.domain.Page<TransferResponse> staff(@RequestParam UUID customerId,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,@AuthenticationPrincipal Jwt user) { return transfers.staff(customerId,page,size,user); }
    @GetMapping public List<TransferResponse> list(@AuthenticationPrincipal Jwt user) { return transfers.list(user); }
    @GetMapping("/{id}") public TransferResponse get(@PathVariable UUID id,@AuthenticationPrincipal Jwt user) { return transfers.get(id,user); }
    @GetMapping("/by-idempotency-key") public TransferResponse byKey(@RequestParam String key,@AuthenticationPrincipal Jwt user) { return transfers.byKey(key,user); }
    @GetMapping("/operations/{operationId}") public TransferResponse byOperation(@PathVariable UUID operationId,@AuthenticationPrincipal Jwt user) { return transfers.byOperation(operationId,user); }
    @PostMapping public ResponseEntity<?> create(@Valid @RequestBody CreateTransferRequest request,@RequestHeader(value="Idempotency-Key",required=false) String key,
            @AuthenticationPrincipal Jwt user,HttpServletRequest servlet) {
        var result=transfers.create(request,key,user);URI location=URI.create("/api/v1/transfers/"+result.id());
        if(result.status()==TransferStatus.FAILED) return ResponseEntity.status(result.failureHttpStatus()).location(location)
                .body(ApiError.of(result.failureHttpStatus(),result.failureCode(),"Transfer was rejected; inspect the transfer resource for its final status",
                        servlet.getRequestURI(),(String)servlet.getAttribute(CorrelationFilter.HEADER),Map.of()));
        return ResponseEntity.status(result.status()==TransferStatus.COMPLETED?201:202).location(location).body(result);
    }
}
