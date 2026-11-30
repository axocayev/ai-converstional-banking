package com.minibank.security;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import static org.junit.jupiter.api.Assertions.*;
class TransferAccessPolicyTest {
    Jwt claims(String role,Set<String> permissions,Set<String> scopes,String caller,String audience) {
        return Jwt.withTokenValue("validated-test-fixture").header("alg","RS256").subject(caller).audience(List.of(audience)).claim("azp",caller)
                .claim("realm_access",Map.of("roles",List.of(role))).claim("resource_access",Map.of("minibank-api",Map.of("roles",permissions))).claim("scope",String.join(" ",scopes)).build();
    }
    @Test void customerTransfersRequireRolePermissionAndScope() {
        var rights=Set.of("transfers:create");
        assertTrue(AccessPolicy.allow(claims("CUSTOMER",rights,rights,"internet-banking","minibank-api"),"POST","/api/v1/transfers",false));
        assertFalse(AccessPolicy.allow(claims("CUSTOMER",rights,Set.of(),"internet-banking","minibank-api"),"POST","/api/v1/transfers",false));
        assertFalse(AccessPolicy.allow(claims("BANK_OPERATOR",rights,rights,"internet-banking","minibank-api"),"POST","/api/v1/transfers",true));
        assertFalse(AccessPolicy.allow(claims("ADMIN",rights,rights,"internet-banking","minibank-api"),"GET","/api/v1/transfers/123",true));
    }
    @Test void durableOutcomeIsRestrictedToTransferServiceAndReadScope() {
        String path="/internal/v1/account-operations/transfers/123/outcome";var scope=Set.of("internal:accounts:operations:read");
        var service=claims("SERVICE",Set.of(),scope,"transfer-service","account-service");
        assertTrue(AccessPolicy.allow(service,"GET",path,true));assertFalse(AccessPolicy.allow(service,"GET",path,false));
        assertFalse(AccessPolicy.allow(service,"POST","/internal/v1/account-operations/transfers",true));
        assertFalse(AccessPolicy.allow(claims("SERVICE",Set.of(),scope,"loan-service","account-service"),"GET",path,true));
        assertFalse(AccessPolicy.allow(claims("SERVICE",Set.of(),scope,"transfer-service","customer-service"),"GET",path,true));
        assertFalse(AccessPolicy.allow(service,"POST","/api/v1/transfers",true));
    }
}
