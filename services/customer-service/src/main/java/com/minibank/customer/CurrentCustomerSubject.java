package com.minibank.customer;

import com.minibank.security.AccessPolicy;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

@Component
public class CurrentCustomerSubject {
    public String require() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof JwtAuthenticationToken token) || !authentication.isAuthenticated()
                || !AccessPolicy.customer(token.getToken())) throw new AccessDeniedException("Customer role required");
        return token.getToken().getSubject();
    }
}
