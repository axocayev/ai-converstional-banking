package com.minibank.foundation;

import java.util.UUID;
import com.minibank.security.AccessPolicy;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

@Component
public class CustomerAccess {
    private final CustomerIdentityResolver identities;
    public CustomerAccess(CustomerIdentityResolver identities) { this.identities = identities; }
    public UUID requireCustomer(Jwt jwt) {
        if (!AccessPolicy.customer(jwt)) throw new AccessDeniedException("Customer role required");
        return identities.resolve(jwt.getSubject());
    }
}
