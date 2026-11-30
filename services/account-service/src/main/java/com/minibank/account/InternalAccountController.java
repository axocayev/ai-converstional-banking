package com.minibank.account;

import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/internal/v1/accounts")
public class InternalAccountController {
    private final AccountRepository accounts;
    private final DelegatedCustomer delegation;
    private final com.minibank.foundation.CustomerIdentityResolver identities;
    public InternalAccountController(AccountRepository accounts, DelegatedCustomer delegation, com.minibank.foundation.CustomerIdentityResolver identities) { this.accounts = accounts; this.delegation = delegation; this.identities=identities; }
    public record AccountEligibility(UUID accountId, UUID customerId, String currency, AccountStatus status) {}
    @GetMapping("/{id}/loan-eligibility")
    public AccountEligibility loanEligibility(@PathVariable UUID id) { return resolveEligibility(id); }
    @GetMapping("/{id}/card-eligibility")
    public AccountEligibility cardEligibility(@PathVariable UUID id) { return resolveEligibility(id); }
    public record DepositEligibility(UUID accountId,UUID customerId,String currency,AccountStatus status,@com.fasterxml.jackson.annotation.JsonFormat(shape=com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING) java.math.BigDecimal availableBalance) {}
    @GetMapping("/{id}/deposit-eligibility")
    public DepositEligibility depositEligibility(@PathVariable UUID id) {
        var eligibility=resolveEligibility(id);
        var account=accounts.findById(id).orElseThrow(AccountProblem::missing);
        return new DepositEligibility(id,eligibility.customerId(),eligibility.currency(),eligibility.status(),account.getBalance());
    }
    private AccountEligibility resolveEligibility(UUID id) {
        var account=accounts.findById(id).orElseThrow(AccountProblem::missing);
        UUID customer=identities.resolve(account.ownerSubject());
        if(account.getCustomerId()!=null && !customer.equals(account.getCustomerId())) throw AccountProblem.missing();
        return new AccountEligibility(id,customer,account.getCurrency(),account.getStatus());
    }
    @GetMapping("/{id}/ownership")
    public ResponseEntity<Void> ownership(@PathVariable UUID id,
            @RequestHeader(value = DelegatedCustomer.HEADER, required = false) String customerAuthorization,
            @RequestParam(required = false) UUID customerId, @AuthenticationPrincipal Jwt service) {
        if (customerId != null) throw new AccountProblem(400, "INVALID_REQUEST", "Customer IDs are not accepted as ownership proof");
        String permission = "card-service".equals(service.getClaimAsString("azp")) ? "cards:order" : "transfers:create";
        var owner = delegation.require(customerAuthorization, permission);
        accounts.bindLegacyOwnership(owner.subject(), owner.customerId());
        if (accounts.findByIdAndOwnerSubjectAndCustomerId(id, owner.subject(), owner.customerId()).isEmpty()) throw AccountProblem.missing();
        return ResponseEntity.noContent().build();
    }
}
