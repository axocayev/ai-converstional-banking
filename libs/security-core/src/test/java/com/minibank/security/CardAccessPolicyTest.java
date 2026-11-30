package com.minibank.security;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import static org.junit.jupiter.api.Assertions.*;

class CardAccessPolicyTest {
    Jwt token(String role,Set<String> permissions,Set<String> scopes,String client,String audience) {
        return Jwt.withTokenValue("validated-test-fixture").header("alg","RS256").subject(client).audience(List.of(audience))
                .claim("azp",client).claim("realm_access",Map.of("roles",List.of(role)))
                .claim("resource_access",Map.of("minibank-api",Map.of("roles",permissions))).claim("scope",String.join(" ",scopes)).build();
    }
    @Test void customerCardRoutesRequirePermissionAndCannotReviewOrApprove() {
        var customer=token("CUSTOMER",Set.of("cards:order"),Set.of("cards:order"),"internet-banking","minibank-api");
        for(String path:List.of("/api/v1/cards/products","/api/v1/cards/orders","/api/v1/cards/orders/123","/api/v1/cards")) assertTrue(AccessPolicy.allow(customer,"GET",path,false));
        assertTrue(AccessPolicy.allow(customer,"POST","/api/v1/cards/orders",false));
        assertTrue(AccessPolicy.allow(customer,"POST","/api/v1/cards/123/activate",false));
        assertFalse(AccessPolicy.allow(customer,"POST","/api/v1/cards",false));
        assertFalse(AccessPolicy.allow(customer,"GET","/api/v1/cards/orders/review",false));
        assertFalse(AccessPolicy.allow(customer,"POST","/api/v1/cards/orders/123/approve",false));
        var unscoped=token("CUSTOMER",Set.of("cards:order"),Set.of(),"internet-banking","minibank-api");
        assertFalse(AccessPolicy.allow(unscoped,"POST","/api/v1/cards/orders",true));
    }
    @Test void approvalAndRejectionRequireOperatorRoleBothPermissionsAndBothScopes() {
        var both=Set.of("applications:review","cards:approve");
        for(String action:List.of("approve","reject")) {
            String path="/api/v1/cards/orders/123/"+action;
            assertTrue(AccessPolicy.allow(token("BANK_OPERATOR",both,both,"internet-banking","minibank-api"),"POST",path,false));
            assertFalse(AccessPolicy.allow(token("BANK_OPERATOR",both,Set.of("applications:review"),"internet-banking","minibank-api"),"POST",path,false));
            assertFalse(AccessPolicy.allow(token("BANK_OPERATOR",Set.of("applications:review"),both,"internet-banking","minibank-api"),"POST",path,false));
            assertTrue(AccessPolicy.allow(token("ADMIN",both,both,"internet-banking","minibank-api"),"POST",path,false));
            assertFalse(AccessPolicy.allow(token("ADMIN",Set.of("products:manage"),both,"internet-banking","minibank-api"),"POST",path,false));
        }
    }
    @Test void eligibilityRequiresCardServiceScopeTargetAudienceAndInternalBoundary() {
        String path="/internal/v1/accounts/123/card-eligibility", scope="internal:accounts:cards:validate";
        var service=token("SERVICE",Set.of(),Set.of(scope),"card-service","account-service");
        assertTrue(AccessPolicy.allow(service,"GET",path,true));assertFalse(AccessPolicy.allow(service,"GET",path,false));
        assertFalse(AccessPolicy.allow(service,"GET","/api/v1/cards",true));
        assertFalse(AccessPolicy.allow(token("SERVICE",Set.of(),Set.of(scope),"transfer-service","account-service"),"GET",path,true));
        assertFalse(AccessPolicy.allow(token("SERVICE",Set.of(),Set.of(scope),"card-service","customer-service"),"GET",path,true));
    }
}
