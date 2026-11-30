package com.minibank.account;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/accounts")
public class AccountController {
    private final AccountService accounts;
    public AccountController(AccountService accounts) { this.accounts = accounts; }
    @GetMapping("/staff")
    public org.springframework.data.domain.Page<AccountResponse> staff(@RequestParam UUID customerId,
            @RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="20") @Min(1) @Max(50) int size,
            @AuthenticationPrincipal Jwt jwt) { return accounts.staff(customerId,page,size,jwt); }
    @GetMapping public List<AccountResponse> list(@AuthenticationPrincipal Jwt jwt) { return accounts.list(jwt); }
    @GetMapping("/{id}") public AccountResponse get(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) { return accounts.get(id, jwt); }
    @GetMapping("/{id}/transactions")
    public PageResponse<LedgerEntryResponse> transactions(@PathVariable UUID id,
            @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @AuthenticationPrincipal Jwt jwt) { return accounts.transactions(id, page, size, jwt); }
    @PostMapping
    public ResponseEntity<AccountResponse> open(@Valid @RequestBody CreateAccountRequest request, @AuthenticationPrincipal Jwt jwt) {
        var result = accounts.open(request, jwt);
        return ResponseEntity.created(URI.create("/api/v1/accounts/" + result.id())).body(result);
    }
}
