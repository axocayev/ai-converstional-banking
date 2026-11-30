package com.minibank.customer;

import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/customers")
public class CustomerController {
    private final CustomerService customers;
    public CustomerController(CustomerService customers) { this.customers = customers; }
    @GetMapping("/me")
    public CustomerResponse me() { return customers.me(); }
    @PatchMapping("/me")
    public CustomerResponse updateMe(@Valid @RequestBody UpdateCustomerRequest request) { return customers.updateMe(request); }
    @GetMapping("/search")
    public org.springframework.data.domain.Page<CustomerResponse> search(@RequestParam String q,
            @RequestParam(defaultValue="0") @jakarta.validation.constraints.Min(0) int page,
            @RequestParam(defaultValue="20") @jakarta.validation.constraints.Min(1) @jakarta.validation.constraints.Max(50) int size,
            @AuthenticationPrincipal Jwt jwt) { return customers.search(q,page,size,jwt); }
    @GetMapping("/{id}")
    public CustomerResponse get(@PathVariable UUID id,@AuthenticationPrincipal Jwt jwt) { return customers.forOperator(id,jwt); }
    @PatchMapping("/{id}/status")
    public CustomerResponse status(@PathVariable UUID id, @Valid @RequestBody ChangeCustomerStatusRequest request,
                                   @AuthenticationPrincipal Jwt jwt) { return customers.changeStatus(id, request, jwt); }
    @PostMapping
    public ResponseEntity<CustomerResponse> register(@Valid @RequestBody CreateCustomerRequest request) {
        var result = customers.register(request);
        return ResponseEntity.created(URI.create("/api/v1/customers/me")).body(result);
    }
    /** Compatibility collection: only the authenticated customer's single canonical aggregate. */
    @GetMapping
    public List<CustomerResponse> list() { return List.of(customers.me()); }
}
