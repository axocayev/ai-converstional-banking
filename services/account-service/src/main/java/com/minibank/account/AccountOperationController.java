package com.minibank.account;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/internal/v1/account-operations")
public class AccountOperationController {
    private final PostingService postings;
    private final PostingTransaction transactions;
    public AccountOperationController(PostingService postings, PostingTransaction transactions) { this.postings = postings; this.transactions = transactions; }
    @PostMapping("/transfers")
    public OperationResponse transfer(@Valid @RequestBody TransferPostingRequest request,
            @RequestHeader("Idempotency-Key") @Pattern(regexp="[A-Za-z0-9._:-]{1,128}") String key,
            @RequestHeader(value=DelegatedCustomer.HEADER,required=false) String proof, @AuthenticationPrincipal Jwt service) {
        return postings.transfer(request,key,service,proof);
    }
    @PostMapping("/transfers/expire")
    public TransferPostingOutcome expireTransfer(@Valid @RequestBody TransferPostingRequest request,
            @RequestHeader("Idempotency-Key") @Pattern(regexp="[A-Za-z0-9._:-]{1,128}") String key, @AuthenticationPrincipal Jwt service) {
        return postings.expireTransfer(request,key,service);
    }
    @PostMapping("/loan-disbursements")
    public OperationResponse loan(@Valid @RequestBody LoanDisbursementRequest request,
            @RequestHeader("Idempotency-Key") @Pattern(regexp="[A-Za-z0-9._:-]{1,128}") String key, @AuthenticationPrincipal Jwt service) {
        return postings.loan(request,key,service);
    }
    @PostMapping("/deposit-fundings")
    public OperationResponse deposit(@Valid @RequestBody DepositFundingRequest request,
            @RequestHeader("Idempotency-Key") @Pattern(regexp="[A-Za-z0-9._:-]{1,128}") String key,
            @RequestHeader(value=DelegatedCustomer.HEADER,required=false) String proof, @AuthenticationPrincipal Jwt service) {
        return postings.deposit(request,key,service,proof);
    }
    @GetMapping("/loan-disbursements/{id}/outcome") public LoanDisbursementOutcome loanOutcome(@PathVariable UUID id,@AuthenticationPrincipal Jwt service) {
        return transactions.loanOutcome(id,service.getClaimAsString("azp"));
    }
    @GetMapping("/deposit-fundings/{id}/outcome") public DepositFundingOutcome depositOutcome(@PathVariable UUID id,@AuthenticationPrincipal Jwt service) {
        return transactions.depositOutcome(id,service.getClaimAsString("azp"));
    }
    @GetMapping("/transfers/{id}/outcome") public TransferPostingOutcome outcome(@PathVariable UUID id,@AuthenticationPrincipal Jwt service) {
        return transactions.transferOutcome(id,service.getClaimAsString("azp"));
    }
    @GetMapping("/{id}") public OperationResponse get(@PathVariable UUID id, @AuthenticationPrincipal Jwt service) {
        return transactions.read(id,service.getClaimAsString("azp"));
    }
}
