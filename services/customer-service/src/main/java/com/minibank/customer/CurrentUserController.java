package com.minibank.customer;

import java.util.Set;
import java.util.UUID;
import com.minibank.security.AccessPolicy;
import com.minibank.security.KeycloakAuthorities;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CurrentUserController {
    public record CurrentUser(String subject, UUID customerId, String username, Set<String> roles, Set<String> permissions) {}
    private final CustomerIdentityService identities;
    public CurrentUserController(CustomerIdentityService identities) { this.identities = identities; }
    @GetMapping("/api/v1/me")
    public CurrentUser me(@AuthenticationPrincipal Jwt jwt) {
        var permissions = new java.util.TreeSet<>(KeycloakAuthorities.permissions(jwt));
        permissions.retainAll(KeycloakAuthorities.scopes(jwt));
        return new CurrentUser(jwt.getSubject(), AccessPolicy.customer(jwt) ? identities.getOrCreate(jwt.getSubject()) : null,
                jwt.getClaimAsString("preferred_username"), KeycloakAuthorities.roles(jwt), permissions);
    }
}
