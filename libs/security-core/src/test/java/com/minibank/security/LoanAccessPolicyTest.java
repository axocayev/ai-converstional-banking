package com.minibank.security;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import static org.junit.jupiter.api.Assertions.*;
class LoanAccessPolicyTest {
    Jwt token(String role,Set<String> permissions,Set<String> scopes,String client,String audience) {
        return Jwt.withTokenValue("validated-test-fixture").header("alg","RS256").subject(client).audience(List.of(audience)).claim("azp",client)
            .claim("realm_access",Map.of("roles",List.of(role))).claim("resource_access",Map.of("minibank-api",Map.of("roles",permissions))).claim("scope",String.join(" ",scopes)).build();
    }
    @Test void operatorAndAdminNeedApprovalPermissionAndScopeForDecisions() {
        var permission=Set.of("loans:approve");String path="/api/v1/loans/applications/123/approve";
        for(String role:List.of("BANK_OPERATOR","ADMIN")) {
            assertTrue(AccessPolicy.allow(token(role,permission,permission,"staff","minibank-api"),"POST",path,false));
            assertFalse(AccessPolicy.allow(token(role,permission,Set.of(),"staff","minibank-api"),"POST",path,true));
            assertFalse(AccessPolicy.allow(token(role,Set.of(),permission,"staff","minibank-api"),"POST",path,true));
        }
        assertFalse(AccessPolicy.allow(token("CUSTOMER",permission,permission,"customer","minibank-api"),"POST",path,false));
        assertFalse(AccessPolicy.allow(token("BANK_OPERATOR",Set.of("applications:review"),Set.of("applications:review"),"staff","minibank-api"),"POST",path,false));
    }
    @Test void humanCustomersCannotReadInternalLoanOwnershipOrReceipts() {
        var scope=Set.of("internal:accounts:loans:validate");String path="/internal/v1/accounts/123/loan-eligibility";
        assertTrue(AccessPolicy.allow(token("SERVICE",Set.of(),scope,"loan-service","account-service"),"GET",path,true));
        assertFalse(AccessPolicy.allow(token("SERVICE",Set.of(),scope,"transfer-service","account-service"),"GET",path,true));
        assertFalse(AccessPolicy.allow(token("SERVICE",Set.of(),scope,"loan-service","account-service"),"GET",path,false));
        String receipt="/internal/v1/account-operations/loan-disbursements/123/outcome";
        assertTrue(AccessPolicy.allow(token("SERVICE",Set.of(),Set.of("internal:accounts:operations:read"),"loan-service","account-service"),"GET",receipt,true));
        assertFalse(AccessPolicy.allow(token("SERVICE",Set.of(),Set.of("internal:accounts:operations:read"),"transfer-service","account-service"),"GET",receipt,true));
    }
}
