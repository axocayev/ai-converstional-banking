package com.minibank.security;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import com.minibank.security.testing.JwtFixture;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.*;
import static org.junit.jupiter.api.Assertions.*;

class JwtPolicyTest {
    @Test
    void staffRoutesRequireSpecificRolesPermissionsAndScopes() {
        var decoder=JwtFixture.decoder("customer-service");
        var customer=decoder.decode(JwtFixture.customer("alice"));
        var operator=decoder.decode(JwtFixture.operator());
        var unscoped=decoder.decode(JwtFixture.token("operator","BANK_OPERATOR",Set.of("customers:read"),Set.of(),"minibank-api","internet-banking",Instant.now().plusSeconds(300)));
        var admin=decoder.decode(JwtFixture.token("admin","ADMIN",Set.of("products:manage","users:manage","customers:read"),Set.of("products:manage","users:manage","customers:read"),"minibank-api","internet-banking",Instant.now().plusSeconds(300)));
        assertFalse(AccessPolicy.allow(customer,"GET","/api/v1/customers/search",false));
        assertFalse(AccessPolicy.allow(unscoped,"GET","/api/v1/customers/search",false));
        assertTrue(AccessPolicy.allow(operator,"GET","/api/v1/customers/search",false));
        assertFalse(AccessPolicy.allow(operator,"PUT","/api/v1/users/123/roles",false));
        assertFalse(AccessPolicy.allow(operator,"POST","/api/v1/cards/products/manage",false));
        assertTrue(AccessPolicy.allow(admin,"PUT","/api/v1/users/123/roles",false));
        assertTrue(AccessPolicy.allow(admin,"PATCH","/api/v1/cards/products/manage/123/deactivate",false));
        assertFalse(AccessPolicy.allow(admin,"POST","/api/v1/accounts",false));
    }
    @Test
    void verifiesCryptographicSignatureIssuerAudienceAndLifetime() {
        var decoder = JwtFixture.decoder("account-service");
        assertEquals("alice", decoder.decode(JwtFixture.customer("alice")).getSubject());
        assertThrows(JwtException.class, () -> decoder.decode("not-a-jwt"));
        for (String audience : List.of("minibank-api", "wrong-api")) {
            String token = JwtFixture.token("alice", "CUSTOMER", Set.of(), Set.of(), audience, "internet-banking",
                    audience.equals("wrong-api") ? Instant.now().plusSeconds(300) : Instant.now().minusSeconds(300));
            assertThrows(JwtException.class, () -> decoder.decode(token));
        }
        var claims = JwtClaimsSet.builder().issuer(JwtFixture.ISSUER).subject("alice").issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300)).audience(List.of("minibank-api")).build();
        assertThrows(JwtException.class, () -> decoder.decode(JwtFixture.sign(claims, true)));
        var wrongIssuer = JwtClaimsSet.from(claims).issuer("https://untrusted.example.test").build();
        assertThrows(JwtException.class, () -> decoder.decode(JwtFixture.sign(wrongIssuer, false)));
        var missingExpiry = JwtClaimsSet.builder().issuer(JwtFixture.ISSUER).subject("alice")
                .issuedAt(Instant.now()).audience(List.of("minibank-api")).build();
        assertThrows(JwtException.class, () -> decoder.decode(JwtFixture.sign(missingExpiry, false)));
        var missingSubject = JwtClaimsSet.builder().issuer(JwtFixture.ISSUER)
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300)).audience(List.of("minibank-api")).build();
        assertThrows(JwtException.class, () -> decoder.decode(JwtFixture.sign(missingSubject, false)));
        var missingAudience = JwtClaimsSet.builder().issuer(JwtFixture.ISSUER).subject("alice")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300)).build();
        assertThrows(JwtException.class, () -> decoder.decode(JwtFixture.sign(missingAudience, false)));
    }
    @Test
    void requiresRolePermissionAndOAuthScopeWithoutImplicitAdminPrivileges() {
        var decoder = JwtFixture.decoder("account-service");
        var customer = decoder.decode(JwtFixture.customer("alice"));
        assertTrue(AccessPolicy.allow(customer, "GET", "/api/v1/accounts", false));
        assertFalse(AccessPolicy.allow(customer, "GET", "/api/v1/loans/applications/review", false));
        var readOnly = decoder.decode(JwtFixture.token("alice", "CUSTOMER", Set.of("accounts:read"), Set.of("accounts:read"),
                "minibank-api", "internet-banking", Instant.now().plusSeconds(300)));
        assertTrue(AccessPolicy.allow(readOnly, "GET", "/api/v1/accounts", false));
        assertFalse(AccessPolicy.allow(readOnly, "POST", "/api/v1/accounts", false));
        assertTrue(new KeycloakAuthorities().convert(customer).stream().anyMatch(a -> a.getAuthority().equals("ROLE_CUSTOMER")));
        assertTrue(new KeycloakAuthorities().convert(customer).stream().anyMatch(a -> a.getAuthority().equals("PERM_accounts:read")));
        var operator = decoder.decode(JwtFixture.operator());
        assertTrue(AccessPolicy.allow(operator, "POST", "/api/v1/loans/applications/123/approve", false));
        assertFalse(AccessPolicy.allow(operator, "GET", "/api/v1/accounts", false));
        var noScope = decoder.decode(JwtFixture.token("operator", "BANK_OPERATOR", JwtFixture.OPERATOR_PERMISSIONS,
                Set.of(), "minibank-api", "internet-banking", Instant.now().plusSeconds(300)));
        assertFalse(AccessPolicy.allow(noScope, "GET", "/api/v1/loans/applications/review", false));
        var noPermission = decoder.decode(JwtFixture.token("operator", "BANK_OPERATOR", Set.of(),
                JwtFixture.OPERATOR_PERMISSIONS, "minibank-api", "internet-banking", Instant.now().plusSeconds(300)));
        assertFalse(AccessPolicy.allow(noPermission, "GET", "/api/v1/loans/applications/review", false));
        var admin = decoder.decode(JwtFixture.token("admin", "ADMIN", Set.of("users:manage"), Set.of("users:manage"),
                "minibank-api", "internet-banking", Instant.now().plusSeconds(300)));
        assertTrue(AccessPolicy.allow(admin, "GET", "/api/v1/users/lookup", false));
        assertFalse(AccessPolicy.allow(admin, "GET", "/api/v1/users", false));
        assertFalse(AccessPolicy.allow(admin, "POST", "/api/v1/loans/applications/123/approve", false));
    }
    @Test
    void serviceTokensNeedCorrectAudienceScopeAndAllowlistedClient() {
        var decoder = JwtFixture.decoder("account-service");
        var service = decoder.decode(JwtFixture.service("card-service", "account-service", Set.of("internal:accounts:ownership")));
        assertTrue(AccessPolicy.allow(service, "GET", "/internal/v1/accounts/123/ownership", true));
        assertFalse(AccessPolicy.allow(service, "GET", "/internal/v1/accounts/123/ownership", false));
        assertFalse(AccessPolicy.allow(service, "GET", "/api/v1/accounts", true));
        for (var client : List.of("loan-service", "untrusted-client")) {
            var wrongClient = decoder.decode(JwtFixture.service(client, "account-service", Set.of("internal:accounts:ownership")));
            assertFalse(AccessPolicy.allow(wrongClient, "GET", "/internal/v1/accounts/123/ownership", true));
        }
        assertThrows(JwtException.class, () -> decoder.decode(JwtFixture.service("card-service", "customer-service", Set.of("internal:accounts:ownership"))));
    }
}
