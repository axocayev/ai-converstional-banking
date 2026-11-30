package com.minibank.foundation;
import java.util.*;
import java.time.Instant;
import com.minibank.security.*;
import com.minibank.security.testing.JwtFixture;
import org.junit.jupiter.api.*;
import org.springframework.mock.web.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.jwt.*;
import static org.junit.jupiter.api.Assertions.*;
class AiDelegationFilterTest {
 final JwtDecoder decoder=JwtFixture.decoder("account-service");
 @AfterEach void clear(){SecurityContextHolder.clearContext();}
 void service(String scope){var jwt=decoder.decode(JwtFixture.service("ai-orchestrator-service","account-service",Set.of(scope)));SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt,new KeycloakAuthorities().convert(jwt)));}
 @Test void requiresTwoValidatedTokensAndRestoresCallerAfterRequest() throws Exception {service("ai:accounts:read");var original=SecurityContextHolder.getContext().getAuthentication();var req=new MockHttpServletRequest("GET","/api/v1/accounts");req.addHeader(AiDelegationFilter.HEADER,"Bearer "+JwtFixture.customer("alice"));var res=new MockHttpServletResponse();new AiDelegationFilter(decoder,"account-service").doFilter(req,res,(a,b)->{assertEquals("alice",SecurityContextHolder.getContext().getAuthentication().getName());assertEquals("ai-orchestrator-service",req.getAttribute("aiDelegatingClient"));});assertSame(original,SecurityContextHolder.getContext().getAuthentication());}
 @Test void missingAndInvalidDelegatedTokensDenyBeforeController() throws Exception {for(String delegated:List.of("", "Bearer invalid", "Bearer "+JwtFixture.token("alice","CUSTOMER",JwtFixture.CUSTOMER_PERMISSIONS,JwtFixture.CUSTOMER_PERMISSIONS,"wrong-audience","internet-banking",Instant.now().plusSeconds(60)),"Bearer "+JwtFixture.token("alice","CUSTOMER",JwtFixture.CUSTOMER_PERMISSIONS,JwtFixture.CUSTOMER_PERMISSIONS,"minibank-api","internet-banking",Instant.now().minusSeconds(300)))){service("ai:accounts:read");var req=new MockHttpServletRequest("GET","/api/v1/accounts");req.addHeader(AiDelegationFilter.HEADER,delegated);var res=new MockHttpServletResponse();new AiDelegationFilter(decoder,"account-service").doFilter(req,res,(a,b)->fail("Controller must not run"));assertEquals(401,res.getStatus());}}
 @Test void wrongServiceScopeAndWrongUserPermissionDeny() throws Exception {service("ai:loans:read");var req=new MockHttpServletRequest("GET","/api/v1/accounts");req.addHeader(AiDelegationFilter.HEADER,"Bearer "+JwtFixture.customer("alice"));var res=new MockHttpServletResponse();new AiDelegationFilter(decoder,"account-service").doFilter(req,res,(a,b)->fail());assertEquals(403,res.getStatus());service("ai:accounts:read");var unscoped=JwtFixture.token("alice","CUSTOMER",Set.of("accounts:read"),Set.of(),"minibank-api","internet-banking",Instant.now().plusSeconds(60));req=new MockHttpServletRequest("GET","/api/v1/accounts");req.addHeader(AiDelegationFilter.HEADER,"Bearer "+unscoped);res=new MockHttpServletResponse();new AiDelegationFilter(decoder,"account-service").doFilter(req,res,(a,b)->fail());assertEquals(403,res.getStatus());}
 @Test void routeAllowlistDeniesAdminAndUnknownOperations() throws Exception {assertNull(AiDelegationFilter.grant("POST","/api/v1/accounts"));assertNull(AiDelegationFilter.grant("POST","/api/v1/users/123/roles"));service("ai:accounts:read");var res=new MockHttpServletResponse();new AiDelegationFilter(decoder,"account-service").doFilter(new MockHttpServletRequest("POST","/api/v1/accounts"),res,(a,b)->fail());assertEquals(403,res.getStatus());}
 @Test void rejectsOuterTokenWrongAudience(){assertThrows(JwtException.class,()->decoder.decode(JwtFixture.service("ai-orchestrator-service","loan-service",Set.of("ai:accounts:read"))));}
 @Test void transferApprovalIsNeverAnAiDelegationRoute(){
  String id=UUID.randomUUID().toString();
  assertNull(AiDelegationFilter.grant("POST","/api/v1/ai/transfers/"+id+"/confirm"));
  assertNull(AiDelegationFilter.grant("POST","/api/v1/ai/transfers/"+id+"/cancel"));
  assertEquals("ai:transfers:preview",AiDelegationFilter.grant("POST","/api/v1/accounts/transfer-preview/recipient").scope());
  assertEquals("ai:transfers:create",AiDelegationFilter.grant("GET","/api/v1/transfers").scope());
  assertEquals("ai:transfers:create",AiDelegationFilter.grant("GET","/api/v1/transfers/by-idempotency-key").scope());
  assertEquals("ai:transfers:create",AiDelegationFilter.grant("GET","/api/v1/transfers/operations/"+id).scope());
 }
}
