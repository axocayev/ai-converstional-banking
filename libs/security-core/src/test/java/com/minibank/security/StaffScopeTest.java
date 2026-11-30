package com.minibank.security;

import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import static org.junit.jupiter.api.Assertions.*;

class StaffScopeTest {
 private final UUID assigned=UUID.randomUUID(), other=UUID.randomUUID();
 private Jwt token(String role,String permission,String scope,Object ids) {
  var builder=Jwt.withTokenValue("test").header("alg","none").subject("staff").issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60))
   .claim("realm_access",Map.of("roles",List.of(role))).claim("resource_access",Map.of("minibank-api",Map.of("roles",List.of(permission)))).claim("scope",scope);
  if(ids!=null)builder.claim("assigned_customer_ids",ids);return builder.build();
 }
 @Test void operatorCanReadOnlyAssignedCustomer(){var jwt=token("BANK_OPERATOR","customers:read","customers:read",List.of(assigned.toString()));assertTrue(StaffScope.allowed(jwt,assigned));assertThrows(AccessDeniedException.class,()->StaffScope.require(jwt,other));}
 @Test void missingPermissionOrScopeOrAssignmentDenies(){assertFalse(StaffScope.allowed(token("BANK_OPERATOR","customers:read","",List.of(assigned.toString())),assigned));assertFalse(StaffScope.allowed(token("BANK_OPERATOR","loans:approve","customers:read",List.of(assigned.toString())),assigned));assertFalse(StaffScope.allowed(token("BANK_OPERATOR","customers:read","customers:read",null),assigned));}
 @Test void malformedAssignmentFailsClosed(){assertTrue(StaffScope.assigned(token("BANK_OPERATOR","customers:read","customers:read",List.of("invalid"))).isEmpty());}
 @Test void adminRequiresCustomerReadPermission(){assertTrue(StaffScope.allowed(token("ADMIN","customers:read","customers:read",null),other));assertFalse(StaffScope.allowed(token("ADMIN","products:manage","products:manage",null),other));}
}
