package com.minibank.ai.orchestrator.transfer;

import java.util.*;
import com.minibank.ai.TransferAction;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import com.minibank.foundation.ApiProblem;

@RestController @RequestMapping("/api/v1/ai")
@ConditionalOnProperty(name="AI_BANKING_TOOLS_ENABLED",havingValue="true")
@PreAuthorize("hasRole('CUSTOMER') and hasAuthority('PERM_transfers:create') and hasAuthority('SCOPE_transfers:create')")
public class TransferApprovalController {
    private final ConfirmedTransferService service;
    public TransferApprovalController(ConfirmedTransferService service){this.service=service;}
    public record Confirmation(boolean confirmed) {}
    @PostMapping("/transfers/{id}/confirm")
    public ResponseEntity<TransferAction> confirm(@PathVariable UUID id,@RequestBody Confirmation body,@AuthenticationPrincipal Jwt user){
        if(!body.confirmed())throw new ApiProblem(400,"EXPLICIT_CONFIRMATION_REQUIRED","Explicit confirmation is required");
        var action=service.executeConfirmedTransfer(id,user,trace());
        return response(action);
    }
    @PostMapping("/transfers/{id}/cancel") public TransferAction cancel(@PathVariable UUID id,@AuthenticationPrincipal Jwt user){return service.cancel(id,user,trace());}
    @GetMapping("/transfers/{id}") public ResponseEntity<TransferAction> get(@PathVariable UUID id,@AuthenticationPrincipal Jwt user){return response(service.get(id,user,trace()));}
    @GetMapping("/sessions/{id}/transfers") public List<TransferAction> list(@PathVariable UUID id,@AuthenticationPrincipal Jwt user){return service.list(id,user,trace());}
    private static ResponseEntity<TransferAction> response(TransferAction action){return ResponseEntity.status(Set.of("PROCESSING","UNKNOWN").contains(action.status())?202:200).cacheControl(CacheControl.noStore()).body(action);}
    private static String trace(){String trace=org.slf4j.MDC.get("correlationId");return trace==null?UUID.randomUUID().toString():trace;}
}
