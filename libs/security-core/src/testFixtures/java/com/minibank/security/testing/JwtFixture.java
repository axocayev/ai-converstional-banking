package com.minibank.security.testing;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import com.minibank.security.JwtValidation;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.*;

/** Ephemeral cryptographic fixtures only. Never packaged in an application or accepted by Keycloak. */
public final class JwtFixture {
    public static final String ISSUER = "http://localhost:8180/realms/minibank";
    public static final Set<String> CUSTOMER_PERMISSIONS = Set.of("accounts:read", "accounts:open", "transfers:create", "cards:order", "loans:apply", "deposits:open");
    public static final Set<String> OPERATOR_PERMISSIONS = Set.of("applications:review", "loans:approve", "customers:read", "customers:manage", "cards:approve");
    private static final RSAKey KEY = key();
    private static RSAKey key() {
        try { return new RSAKeyGenerator(2048).keyID(UUID.randomUUID().toString()).generate(); }
        catch (Exception ex) { throw new IllegalStateException(ex); }
    }
    public static NimbusJwtDecoder decoder(String internalAudience) {
        try {
            var decoder = NimbusJwtDecoder.withPublicKey(KEY.toRSAPublicKey()).build();
            decoder.setJwtValidator(JwtValidation.validator(ISSUER, "minibank-api", internalAudience));
            return decoder;
        } catch (Exception ex) { throw new IllegalStateException(ex); }
    }
    public static String customer(String subject) {
        return token(subject, "CUSTOMER", CUSTOMER_PERMISSIONS, CUSTOMER_PERMISSIONS, "minibank-api", "internet-banking", Instant.now().plusSeconds(300));
    }
    public static String operator() { return operator(customerId("alice")); }
    public static String operator(UUID... assigned) {
        return token("operator", "BANK_OPERATOR", OPERATOR_PERMISSIONS, OPERATOR_PERMISSIONS, "minibank-api", "internet-banking", Instant.now().plusSeconds(300), assigned);
    }
    public static String service(String client, String audience, Set<String> scopes) {
        return token("service-account-" + client, "SERVICE", Set.of(), scopes, audience, client, Instant.now().plusSeconds(300));
    }
    public static String token(String subject, String role, Set<String> permissions, Set<String> scopes,
                               String audience, String azp, Instant expiry) {
        return token(subject,role,permissions,scopes,audience,azp,expiry,new UUID[0]);
    }
    public static String token(String subject, String role, Set<String> permissions, Set<String> scopes,
                               String audience, String azp, Instant expiry, UUID... assigned) {
        var claims = JwtClaimsSet.builder().issuer(ISSUER).subject(subject).audience(List.of(audience))
                .issuedAt(Instant.now().minusSeconds(600)).expiresAt(expiry)
                .claim("azp", azp).claim("preferred_username", subject)
                .claim("realm_access", Map.of("roles", List.of(role)))
                .claim("resource_access", Map.of("minibank-api", Map.of("roles", permissions)))
                .claim("scope", String.join(" ", scopes))
                .claim("assigned_customer_ids", java.util.Arrays.stream(assigned).map(UUID::toString).toList()).build();
        return sign(claims, false);
    }
    public static String sign(JwtClaimsSet claims, boolean untrustedKey) {
        var key = untrustedKey ? key() : KEY;
        var encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key)));
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.RS256).keyId(key.getKeyID()).build(), claims)).getTokenValue();
    }
    public static UUID customerId(String subject) {
        return UUID.nameUUIDFromBytes(("test-only:" + subject).getBytes(StandardCharsets.UTF_8));
    }
    private JwtFixture() {}
}
