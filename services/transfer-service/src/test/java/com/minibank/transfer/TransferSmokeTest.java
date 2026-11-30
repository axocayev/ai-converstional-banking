package com.minibank.transfer;

import java.util.*;
import java.time.Instant;
import com.minibank.security.testing.JwtFixture;
import com.minibank.foundation.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @Import(TransferSmokeTest.Keys.class)
class TransferSmokeTest {
    @TestConfiguration static class Keys { @Bean @Primary JwtDecoder fixtureDecoder() { return JwtFixture.decoder("transfer-service"); } }
    @Autowired MockMvc mvc;@Autowired ObjectMapper mapper;@Autowired JdbcTemplate jdbc;
    @MockitoBean CustomerIdentityResolver identities;@MockitoBean AccountOwnershipClient ownership;@MockitoBean AccountPostingClient posting;
    static final String BODY="{\"sourceAccountId\":\"11111111-1111-4111-8111-111111111111\",\"destinationAccountId\":\"22222222-2222-4222-8222-222222222222\",\"amount\":\"1.00\",\"currency\":\"AZN\"}";
    String customer(String user) { return "Bearer "+JwtFixture.customer(user); }
    @BeforeEach void reset() {
        jdbc.update("delete from transfer_outbox");jdbc.update("delete from transfers");jdbc.update("delete from transfer_request_locks");
        when(identities.resolve(anyString())).thenAnswer(call -> JwtFixture.customerId(call.getArgument(0)));
        when(posting.outcome(any())).thenReturn(Optional.empty());
    }
    @Test void missingInvalidExpiredAudienceRoleAndScopeAreDenied() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());mvc.perform(get("/api/v1/transfers")).andExpect(status().isUnauthorized());
        for(String token:List.of("broken",JwtFixture.token("alice","CUSTOMER",JwtFixture.CUSTOMER_PERMISSIONS,JwtFixture.CUSTOMER_PERMISSIONS,"minibank-api","internet-banking",Instant.now().minusSeconds(300)),JwtFixture.token("alice","CUSTOMER",JwtFixture.CUSTOMER_PERMISSIONS,JwtFixture.CUSTOMER_PERMISSIONS,"wrong-api","internet-banking",Instant.now().plusSeconds(300))))
            mvc.perform(get("/api/v1/transfers").header("Authorization","Bearer "+token)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/transfers").header("Authorization","Bearer "+JwtFixture.operator())).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/transfers").header("Authorization","Bearer "+JwtFixture.token("alice","CUSTOMER",Set.of("transfers:create"),Set.of(),"minibank-api","internet-banking",Instant.now().plusSeconds(300))).header("Idempotency-Key","scope").contentType("application/json").content(BODY)).andExpect(status().isForbidden());
    }
    @Test void uncertainPostingIsDurablePendingAndOwnershipIsEnforced() throws Exception {
        var created=mvc.perform(post("/api/v1/transfers").header("Authorization",customer("alice")).header("Idempotency-Key","pending")
                .header("X-Correlation-ID","transfer-smoke").contentType("application/json").content(BODY)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING")).andExpect(header().string("X-Correlation-ID","transfer-smoke")).andReturn().getResponse();
        String id=mapper.readTree(created.getContentAsString()).get("id").asText();
        mvc.perform(get("/api/v1/transfers/"+id).header("Authorization",customer("bob"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/transfers?customerId="+UUID.randomUUID()).header("Authorization",customer("alice"))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/transfers").header("Authorization",customer("alice")).header("Idempotency-Key","pending").contentType("application/json").content(BODY.replace("1.00","2.00"))).andExpect(status().isConflict());
        assertEquals(0,jdbc.queryForObject("select count(*) from transfer_outbox",Integer.class));
        doThrow(new ApiProblem(404,"ACCOUNT_NOT_FOUND","Account not found")).when(ownership).requireOwned(any());
        mvc.perform(post("/api/v1/transfers").header("Authorization",customer("bob")).header("Idempotency-Key","foreign").contentType("application/json").content(BODY)).andExpect(status().isNotFound());
    }
    @Test void validatesMissingKeyAmountsCurrencyAndForgedIdentity() throws Exception {
        mvc.perform(post("/api/v1/transfers").header("Authorization",customer("alice")).contentType("application/json").content(BODY)).andExpect(status().isBadRequest());
        for(String body:List.of("{}",BODY.replace("1.00","0.00"),BODY.replace("1.00","0.001"),BODY.replace("}",",\"customerId\":\""+UUID.randomUUID()+"\"}")))
            mvc.perform(post("/api/v1/transfers").header("Authorization",customer("alice")).header("Idempotency-Key","invalid").contentType("application/json").content(body)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/transfers").header("Authorization",customer("alice")).header("Idempotency-Key","currency").contentType("application/json").content(BODY.replace("AZN","USD"))).andExpect(status().isUnprocessableEntity());
    }
    @Test void retryUsesStoredTransferAndChangedCurrencyReturnsIdempotencyConflict() throws Exception {
        var original=mvc.perform(post("/api/v1/transfers").header("Authorization",customer("alice"))
                .header("Idempotency-Key","replay").contentType("application/json").content(BODY))
                .andExpect(status().isAccepted()).andReturn().getResponse();
        // A retry must remain available even if the source ownership endpoint is unavailable.
        doThrow(new IllegalStateException("Ownership service unavailable")).when(ownership).requireOwned(any());
        mvc.perform(post("/api/v1/transfers").header("Authorization",customer("alice"))
                .header("Idempotency-Key","replay").contentType("application/json").content(BODY))
                .andExpect(status().isAccepted()).andExpect(header().string("Location",original.getHeader("Location")))
                .andExpect(content().json(original.getContentAsString()));
        mvc.perform(post("/api/v1/transfers").header("Authorization",customer("alice"))
                .header("Idempotency-Key","replay").contentType("application/json").content(BODY.replace("AZN","USD")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        verify(ownership,times(1)).requireOwned(any());
        assertEquals(1,jdbc.queryForObject("select count(*) from transfers",Integer.class));
    }
    @Test void receiptLookupsAreReadOnlyAndScopedToSubjectAndCustomer() throws Exception {
        var response=mvc.perform(post("/api/v1/transfers").header("Authorization",customer("alice")).header("Idempotency-Key","receipt")
                .contentType("application/json").content(BODY)).andExpect(status().isAccepted()).andReturn().getResponse();
        String operation=mapper.readTree(response.getContentAsString()).get("operationId").asText();
        clearInvocations(posting);
        for(String path:List.of("/api/v1/transfers/by-idempotency-key?key=receipt","/api/v1/transfers/operations/"+operation)) {
            mvc.perform(get(path).header("Authorization",customer("alice"))).andExpect(status().isOk()).andExpect(jsonPath("$.operationId").value(operation));
            mvc.perform(get(path).header("Authorization",customer("bob"))).andExpect(status().isNotFound());
        }
        verifyNoInteractions(posting);
    }
    @Test void delegatedHistoryRequiresBothCredentialsAndReturnsOnlyTheSignedCustomersTransfers() throws Exception {
        for(String owner:List.of("alice","bob"))mvc.perform(post("/api/v1/transfers").header("Authorization",customer(owner)).header("Idempotency-Key","history-"+owner).contentType("application/json").content(BODY)).andExpect(status().isAccepted());
        clearInvocations(posting);
        String outer="Bearer "+com.minibank.security.testing.JwtFixture.service("ai-orchestrator-service","transfer-service",Set.of("ai:transfers:create"));
        for(String owner:List.of("alice","bob"))mvc.perform(get("/api/v1/transfers").header("Authorization",outer).header("X-Customer-Authorization",customer(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].idempotencyKey").value("history-"+owner));
        mvc.perform(get("/api/v1/transfers").header("Authorization",outer)).andExpect(status().isUnauthorized());
        String wrong="Bearer "+com.minibank.security.testing.JwtFixture.service("ai-orchestrator-service","transfer-service",Set.of("ai:accounts:read"));
        mvc.perform(get("/api/v1/transfers").header("Authorization",wrong).header("X-Customer-Authorization",customer("alice"))).andExpect(status().isForbidden());
        verifyNoInteractions(posting);
    }
}
