package com.minibank.deposit;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import com.minibank.deposit.DepositModels.*;
import com.minibank.security.testing.JwtFixture;
import com.minibank.foundation.CustomerIdentityResolver;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @Import(DepositSmokeTest.Keys.class)
class DepositSmokeTest {
 @TestConfiguration static class Keys {@Bean @Primary JwtDecoder decoder(){return JwtFixture.decoder("deposit-service");}}
 @Autowired MockMvc mvc;@Autowired ObjectMapper mapper;@MockitoBean CustomerIdentityResolver identities;@MockitoBean DepositAccountClient accounts;
 @BeforeEach void setup(){when(identities.resolve(org.mockito.ArgumentMatchers.anyString())).thenAnswer(c->JwtFixture.customerId(c.getArgument(0)));}
 static String bearer(String t){return "Bearer "+t;}
 @Test void jwtAndRoleBoundary() throws Exception {
  mvc.perform(get("/actuator/health")).andExpect(status().isOk());mvc.perform(get("/api/v1/deposits/products")).andExpect(status().isUnauthorized());
  for(String invalid:List.of("bad",JwtFixture.token("alice","CUSTOMER",JwtFixture.CUSTOMER_PERMISSIONS,JwtFixture.CUSTOMER_PERMISSIONS,"minibank-api","internet-banking",Instant.now().minusSeconds(300)),JwtFixture.token("alice","CUSTOMER",JwtFixture.CUSTOMER_PERMISSIONS,JwtFixture.CUSTOMER_PERMISSIONS,"wrong-api","internet-banking",Instant.now().plusSeconds(300))))
   mvc.perform(get("/api/v1/deposits/products").header("Authorization",bearer(invalid))).andExpect(status().isUnauthorized());
  mvc.perform(get("/api/v1/deposits/products").header("Authorization",bearer(JwtFixture.operator()))).andExpect(status().isForbidden());
  mvc.perform(get("/api/v1/deposits/products").header("Authorization",bearer(JwtFixture.customer("alice")))).andExpect(status().isOk()).andExpect(jsonPath("$[0].name").value("Standard Deposit"));
 }
 @Test void pendingApplicationIsScopedAndIdempotent() throws Exception {
  UUID source=UUID.randomUUID();UUID alice=JwtFixture.customerId("alice");
  when(accounts.eligibility(source)).thenReturn(new Eligibility(source,alice,"AZN","ACTIVE",new BigDecimal("1000.00")));
  when(accounts.outcome(org.mockito.ArgumentMatchers.any())).thenReturn(Optional.empty());
  String token=bearer(JwtFixture.customer("alice"));String json="{\"productId\":\"11111111-0000-4000-8000-000000000001\",\"sourceAccountId\":\""+source+"\",\"amount\":\"500.00\",\"termMonths\":6}";
  var response=mvc.perform(post("/api/v1/deposits/applications").header("Authorization",token).header("Idempotency-Key","deposit-test-1").contentType("application/json").content(json)).andExpect(status().isAccepted()).andReturn().getResponse();
  String id=mapper.readTree(response.getContentAsString()).get("id").asText();
  mvc.perform(post("/api/v1/deposits/applications").header("Authorization",token).header("Idempotency-Key","deposit-test-1").contentType("application/json").content(json)).andExpect(status().isAccepted()).andExpect(jsonPath("$.id").value(id));
  mvc.perform(get("/api/v1/deposits/applications/"+id).header("Authorization",bearer(JwtFixture.customer("bob")))).andExpect(status().isNotFound());
  mvc.perform(post("/api/v1/deposits/applications").header("Authorization",token).header("Idempotency-Key","deposit-test-2").contentType("application/json").content(json.substring(0,json.length()-1)+",\"customerId\":\""+UUID.randomUUID()+"\"}")).andExpect(status().isBadRequest());
 }
 @Test void validatesTermsAndOwnership() throws Exception {
  UUID source=UUID.randomUUID();when(accounts.eligibility(source)).thenReturn(new Eligibility(source,JwtFixture.customerId("bob"),"AZN","ACTIVE",new BigDecimal("1000.00")));
  String json="{\"productId\":\"11111111-0000-4000-8000-000000000001\",\"sourceAccountId\":\""+source+"\",\"amount\":\"500.00\",\"termMonths\":6}";
  mvc.perform(post("/api/v1/deposits/applications").header("Authorization",bearer(JwtFixture.customer("alice"))).header("Idempotency-Key","foreign-1").contentType("application/json").content(json)).andExpect(status().isNotFound());
 }
}
