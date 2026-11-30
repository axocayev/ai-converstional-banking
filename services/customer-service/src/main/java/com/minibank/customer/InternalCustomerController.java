package com.minibank.customer;

import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/internal/v1/customers")
public class InternalCustomerController {
    private final CustomerService customers;
    public InternalCustomerController(CustomerService customers) { this.customers = customers; }
    @GetMapping("/{id}/eligibility")
    @PreAuthorize("hasRole('SERVICE') and hasAuthority('SCOPE_internal:customers:eligibility')")
    public CustomerEligibilityResponse eligibility(@PathVariable UUID id) { return customers.eligibility(id); }
}
