package com.minibank.customer;

import java.util.UUID;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/internal/v1/customer-identities")
public class InternalIdentityController {
    public record Identity(UUID customerId) {}
    private final CustomerIdentityService identities;
    public InternalIdentityController(CustomerIdentityService identities) { this.identities = identities; }
    // The shared security policy requires a scoped SERVICE token and an allowlisted azp.
    @GetMapping("/resolve")
    public Identity resolve(@RequestParam @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 255) String subject) { return new Identity(identities.resolve(subject)); }
}
