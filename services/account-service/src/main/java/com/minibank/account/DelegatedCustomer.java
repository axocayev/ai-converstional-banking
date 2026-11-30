package com.minibank.account;

import java.util.UUID;
import com.minibank.foundation.CustomerIdentityResolver;
import com.minibank.security.AccessPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Component;

@Component
public class DelegatedCustomer {
    public static final String HEADER = "X-Customer-Authorization";
    public record Identity(String subject, UUID customerId) {}
    private final JwtDecoder decoder;
    private final CustomerIdentityResolver identities;
    public DelegatedCustomer(JwtDecoder decoder, CustomerIdentityResolver identities) { this.decoder = decoder; this.identities = identities; }
    public Identity require(String authorization, String permission) {
        if (authorization == null || !authorization.startsWith("Bearer ") || authorization.length() > 16384)
            throw new AccountProblem(401, "UNAUTHORIZED", "A valid delegated customer access token is required");
        org.springframework.security.oauth2.jwt.Jwt token;
        try { token = decoder.decode(authorization.substring(7)); }
        catch (JwtException ex) { throw new AccountProblem(401, "UNAUTHORIZED", "A valid delegated customer access token is required"); }
        if (!AccessPolicy.permit(token, "CUSTOMER", permission)) throw new AccountProblem(403, "FORBIDDEN", "Delegated customer permission is required");
        return new Identity(token.getSubject(), identities.resolve(token.getSubject()));
    }
}
