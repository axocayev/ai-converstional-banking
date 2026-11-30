package com.minibank.ai.tools;

import java.util.UUID;

import org.springframework.security.oauth2.jwt.Jwt;
import com.minibank.security.AccessPolicy;

public final class CustomerContextResolver {
    private final BankingApiClient client;

    public CustomerContextResolver(BankingApiClient client) {
        this.client = client;
    }

    /**
     * Caller must pass the Spring Resource Server's validated principal, never a decoded unverified token.
     */
    public CustomerContext resolve(Jwt validatedUser, String correlation) {
        if (!AccessPolicy.customer(validatedUser)) throw new ToolDenied("CUSTOMER_REQUIRED");
        String trace = correlation != null && correlation.matches("[A-Za-z0-9._:-]{1,128}") ? correlation : UUID.randomUUID().toString();
        var identity = client.identity(validatedUser, trace);
        if (identity == null || !validatedUser.getSubject().equals(identity.subject()) || identity.customerId() == null)
            throw new ToolDenied("TRUSTED_CUSTOMER_REQUIRED");
        return new CustomerContext(validatedUser, identity.customerId(), trace);
    }
}
