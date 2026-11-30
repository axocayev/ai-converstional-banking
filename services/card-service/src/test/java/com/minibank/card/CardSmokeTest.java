package com.minibank.card;

import java.time.Instant;
import java.util.*;
import com.minibank.security.testing.JwtFixture;
import com.minibank.foundation.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.*;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @Import(CardSmokeTest.Keys.class)
class CardSmokeTest {
    static final UUID STANDARD=UUID.fromString("50000000-0000-4000-8000-000000000001");
    static final UUID PREMIUM=UUID.fromString("50000000-0000-4000-8000-000000000002");
    static final UUID ACCOUNT=UUID.fromString("11111111-1111-4111-8111-111111111111");
    @TestConfiguration static class Keys { @Bean @Primary JwtDecoder fixtureDecoder() { return JwtFixture.decoder("card-service"); } }
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean CustomerIdentityResolver identities;
    @MockitoBean AccountOwnershipClient ownership;
    @MockitoBean CardAccountClient accounts;
    @MockitoSpyBean CardOutbox outbox;
    String alice() { return "Bearer "+JwtFixture.customer("alice"); }
    String bob() { return "Bearer "+JwtFixture.customer("bob"); }
    String operator() { return "Bearer "+JwtFixture.operator(); }
    String reviewOnly() { return "Bearer "+JwtFixture.token("operator","BANK_OPERATOR",JwtFixture.OPERATOR_PERMISSIONS,Set.of("applications:review","customers:read"),"minibank-api","internet-banking",Instant.now().plusSeconds(300),JwtFixture.customerId("alice")); }
    @BeforeEach void resetData() {
        if(jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Boolean>) c -> c.getMetaData().getDatabaseProductName().equals("PostgreSQL")))
            jdbc.execute("truncate table card_outbox,card_audit,cards,card_orders cascade");
        else { jdbc.update("delete from card_outbox"); jdbc.update("delete from card_audit"); jdbc.update("delete from cards"); jdbc.update("delete from card_orders"); }
        jdbc.update("update card_products set active=true");
        when(identities.resolve(anyString())).thenAnswer(call -> JwtFixture.customerId(call.getArgument(0)));
        when(accounts.read(any())).thenAnswer(call -> new CardAccountClient.Eligibility(call.getArgument(0),JwtFixture.customerId("alice"),"AZN","ACTIVE"));
    }
    JsonNode create(String key) throws Exception {
        var response=mvc.perform(post("/api/v1/cards/orders").header("Authorization",alice()).header("Idempotency-Key",key)
                .contentType("application/json").content(body(ACCOUNT,STANDARD)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("REQUESTED"))
                .andExpect(header().exists("Location")).andReturn().getResponse();
        return mapper.readTree(response.getContentAsString());
    }
    String body(UUID account,UUID product) { return "{\"accountId\":\""+account+"\",\"productId\":\""+product+"\"}"; }
    void approve(String id) throws Exception { mvc.perform(post("/api/v1/cards/orders/"+id+"/approve").header("Authorization",operator())).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ISSUED")); }
    @Test void validatesJwtAndRoleBoundaries() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/cards/products")).andExpect(status().isUnauthorized()).andExpect(header().string("WWW-Authenticate","Bearer"));
        for(String invalid:List.of("not-a-jwt",JwtFixture.token("alice","CUSTOMER",JwtFixture.CUSTOMER_PERMISSIONS,JwtFixture.CUSTOMER_PERMISSIONS,"minibank-api","internet-banking",Instant.now().minusSeconds(300)),JwtFixture.token("alice","CUSTOMER",JwtFixture.CUSTOMER_PERMISSIONS,JwtFixture.CUSTOMER_PERMISSIONS,"wrong-api","internet-banking",Instant.now().plusSeconds(300))))
            mvc.perform(get("/api/v1/cards").header("Authorization","Bearer "+invalid)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/cards").header("Authorization",operator())).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/cards").header("Authorization",alice()).contentType("application/json").content("{}" )).andExpect(status().isForbidden());
    }
    @Test void seedsTwoProductsWithExactDecimalFees() throws Exception {
        mvc.perform(get("/api/v1/cards/products").header("Authorization",alice())).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Standard Debit")).andExpect(jsonPath("$[0].annualFee").value("0.00"))
                .andExpect(jsonPath("$[1].name").value("Premium Debit")).andExpect(jsonPath("$[1].annualFee").value("30.00"));
    }
    @Test void approvalIssuesExactlyOneSyntheticCardAndActivationIsIdempotent() throws Exception {
        String id=create("lifecycle").get("id").asText(); approve(id); approve(id);
        assertEquals(1,jdbc.queryForObject("select count(*) from cards",Integer.class));
        assertEquals(2,jdbc.queryForObject("select count(*) from card_outbox",Integer.class));
        assertEquals(3,jdbc.queryForObject("select count(*) from card_audit",Integer.class));
        var cards=mapper.readTree(mvc.perform(get("/api/v1/cards").header("Authorization",alice())).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        var card=cards.get(0); assertTrue(card.get("maskedNumber").asText().matches("\\*{4} \\*{4} \\*{4} [0-9]{4}"));
        assertFalse(card.has("pan")); assertFalse(card.has("cvv")); assertFalse(card.has("pin"));
        String cardId=card.get("id").asText();
        mvc.perform(post("/api/v1/cards/"+cardId+"/activate").header("Authorization",bob())).andExpect(status().isNotFound());
        for(int i=0;i<2;i++) mvc.perform(post("/api/v1/cards/"+cardId+"/activate").header("Authorization",alice())).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
        assertEquals(4,jdbc.queryForObject("select count(*) from card_audit",Integer.class));
    }
    @Test void replayCreatesOneOrderAndChangedRequestConflicts() throws Exception {
        String id=create("duplicate").get("id").asText(); assertEquals(id,create("duplicate").get("id").asText());
        mvc.perform(post("/api/v1/cards/orders").header("Authorization",alice()).header("Idempotency-Key","duplicate").contentType("application/json").content(body(ACCOUNT,PREMIUM)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        assertEquals(1,jdbc.queryForObject("select count(*) from card_orders",Integer.class));
        assertEquals(1,jdbc.queryForObject("select count(*) from card_outbox",Integer.class));
    }
    @Test void rejectRecordsReasonAndCannotIssueRejectedOrder() throws Exception {
        String id=create("reject").get("id").asText();
        for(int i=0;i<2;i++) mvc.perform(post("/api/v1/cards/orders/"+id+"/reject").header("Authorization",operator()).contentType("application/json").content("{\"reason\":\"Application not eligible\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));
        mvc.perform(post("/api/v1/cards/orders/"+id+"/approve").header("Authorization",operator())).andExpect(status().isConflict());
        assertEquals(0,jdbc.queryForObject("select count(*) from cards",Integer.class));
        assertEquals(2,jdbc.queryForObject("select count(*) from card_audit",Integer.class));
    }
    @Test void approvalRequiresOperatorPermissionAndBothScopes() throws Exception {
        String id=create("scopes").get("id").asText();
        for(String token:List.of(alice(),reviewOnly(),"Bearer "+JwtFixture.token("admin","ADMIN",Set.of("products:manage"),Set.of("products:manage"),"minibank-api","internet-banking",Instant.now().plusSeconds(300))))
            mvc.perform(post("/api/v1/cards/orders/"+id+"/approve").header("Authorization",token)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/cards/orders/review").header("Authorization",reviewOnly())).andExpect(status().isOk()).andExpect(jsonPath("$.content[0].id").value(id));
        mvc.perform(get("/api/v1/cards/orders/review").header("Authorization",alice())).andExpect(status().isForbidden());
        approve(id);
    }
    @Test void foreignOrdersAndSubmittedIdentityNeverGrantAccess() throws Exception {
        String id=create("ownership").get("id").asText();
        mvc.perform(get("/api/v1/cards/orders/"+id).header("Authorization",bob())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/cards/orders").header("Authorization",bob())).andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(get("/api/v1/cards/orders?customerId="+JwtFixture.customerId("alice")).header("Authorization",bob())).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/cards/orders").header("Authorization",alice()).header("Idempotency-Key","forged").contentType("application/json")
                .content(body(ACCOUNT,STANDARD).replace("}",",\"customerId\":\""+UUID.randomUUID()+"\"}"))).andExpect(status().isBadRequest());
        doThrow(new ApiProblem(404,"ACCOUNT_NOT_FOUND","Account not found")).when(ownership).requireOwned(ACCOUNT);
        mvc.perform(post("/api/v1/cards/orders").header("Authorization",alice()).header("Idempotency-Key","foreign").contentType("application/json").content(body(ACCOUNT,STANDARD))).andExpect(status().isNotFound());
    }
    @Test void validatesInputProductAccountStatusAndCurrency() throws Exception {
        mvc.perform(post("/api/v1/cards/orders").header("Authorization",alice()).contentType("application/json").content("{}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/cards/orders").header("Authorization",alice()).contentType("application/json").content(body(ACCOUNT,STANDARD))).andExpect(status().isBadRequest());
        jdbc.update("update card_products set active=false where id=?",STANDARD);
        mvc.perform(post("/api/v1/cards/orders").header("Authorization",alice()).header("Idempotency-Key","unavailable").contentType("application/json").content(body(ACCOUNT,STANDARD))).andExpect(status().isConflict());
        jdbc.update("update card_products set active=true where id=?",STANDARD);
        when(accounts.read(ACCOUNT)).thenReturn(new CardAccountClient.Eligibility(ACCOUNT,JwtFixture.customerId("alice"),"AZN","BLOCKED"));
        mvc.perform(post("/api/v1/cards/orders").header("Authorization",alice()).header("Idempotency-Key","inactive").contentType("application/json").content(body(ACCOUNT,STANDARD))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACCOUNT_INACTIVE"));
        when(accounts.read(ACCOUNT)).thenReturn(new CardAccountClient.Eligibility(ACCOUNT,JwtFixture.customerId("alice"),"USD","ACTIVE"));
        mvc.perform(post("/api/v1/cards/orders").header("Authorization",alice()).header("Idempotency-Key","currency").contentType("application/json").content(body(ACCOUNT,STANDARD))).andExpect(status().isUnprocessableEntity());
    }
    @Test void approvalAndActivationRecheckAccountAndCustomerEligibility() throws Exception {
        String id=create("recheck").get("id").asText();
        when(accounts.read(ACCOUNT)).thenReturn(new CardAccountClient.Eligibility(ACCOUNT,JwtFixture.customerId("alice"),"AZN","CLOSED"));
        mvc.perform(post("/api/v1/cards/orders/"+id+"/approve").header("Authorization",operator())).andExpect(status().isConflict());
        assertEquals(0,jdbc.queryForObject("select count(*) from cards",Integer.class));
        when(accounts.read(ACCOUNT)).thenReturn(new CardAccountClient.Eligibility(ACCOUNT,JwtFixture.customerId("alice"),"AZN","ACTIVE"));
        when(identities.resolve("alice")).thenThrow(new ApiProblem(403,"CUSTOMER_BLOCKED","Customer blocked"));
        mvc.perform(post("/api/v1/cards/orders/"+id+"/approve").header("Authorization",operator())).andExpect(status().isForbidden());
        org.mockito.Mockito.doReturn(JwtFixture.customerId("alice")).when(identities).resolve("alice"); approve(id);
        UUID card=jdbc.queryForObject("select id from cards",UUID.class);
        when(accounts.read(ACCOUNT)).thenReturn(new CardAccountClient.Eligibility(ACCOUNT,JwtFixture.customerId("alice"),"AZN","BLOCKED"));
        mvc.perform(post("/api/v1/cards/"+card+"/activate").header("Authorization",alice())).andExpect(status().isConflict());
    }
    @Test void issuanceFailureRollsBackCardStatusAuditAndEvent() throws Exception {
        String id=create("rollback").get("id").asText();
        doThrow(new IllegalStateException("Injected outbox failure")).when(outbox).issued(any(),any());
        mvc.perform(post("/api/v1/cards/orders/"+id+"/approve").header("Authorization",operator())).andExpect(status().isInternalServerError());
        assertEquals("REQUESTED",jdbc.queryForObject("select status from card_orders where id=?",String.class,UUID.fromString(id)));
        assertEquals(0,jdbc.queryForObject("select count(*) from cards",Integer.class));
        assertEquals(1,jdbc.queryForObject("select count(*) from card_audit",Integer.class));
        assertEquals(1,jdbc.queryForObject("select count(*) from card_outbox",Integer.class));
    }
    @Test void legacyCanonicalBindingIsFlushedBeforeIssuance() throws Exception {
        UUID id=UUID.randomUUID();
        jdbc.update("insert into card_orders(id,owner_subject,customer_id,account_id,product_id,idempotency_key,status,created_at,updated_at,created_by,version) values(?,'alice',null,?,?,?,'REQUESTED',current_timestamp,current_timestamp,'alice',0)",id,ACCOUNT,STANDARD,"legacy:"+id);
        approve(id.toString());
        assertEquals(JwtFixture.customerId("alice"),jdbc.queryForObject("select customer_id from cards where order_id=?",UUID.class,id));
    }

}
