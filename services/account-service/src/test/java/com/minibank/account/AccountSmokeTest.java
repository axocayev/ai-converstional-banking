package com.minibank.account;

import java.time.Instant;
import com.minibank.security.testing.JwtFixture;
import com.minibank.foundation.CustomerIdentityResolver;
import com.minibank.foundation.AccountOwnershipClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(AccountSmokeTest.Keys.class)
class AccountSmokeTest {
    @TestConfiguration
    static class Keys {
        @Bean @Primary JwtDecoder fixtureDecoder() { return JwtFixture.decoder("account-service"); }
    }
    @Autowired AccountRepository accounts;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @MockitoBean CustomerIdentityResolver identities;
    @BeforeEach
    void identities() {
        org.mockito.Mockito.when(identities.resolve(org.mockito.ArgumentMatchers.anyString()))
                .thenAnswer(call -> JwtFixture.customerId(call.getArgument(0)));
    }
    private static String bearer(String token) { return "Bearer " + token; }
    @Test
    void rejectsMissingInvalidExpiredWrongAudienceAndWrongRole() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/accounts")).andExpect(status().isUnauthorized());
        String expired = JwtFixture.token("alice", "CUSTOMER", JwtFixture.CUSTOMER_PERMISSIONS, JwtFixture.CUSTOMER_PERMISSIONS,
                "minibank-api", "internet-banking", Instant.now().minusSeconds(300));
        String wrongAudience = JwtFixture.token("alice", "CUSTOMER", JwtFixture.CUSTOMER_PERMISSIONS, JwtFixture.CUSTOMER_PERMISSIONS,
                "wrong-api", "internet-banking", Instant.now().plusSeconds(300));
        for (String invalid : java.util.List.of("not-a-jwt", expired, wrongAudience)) {
            mvc.perform(get("/api/v1/accounts").header("Authorization", bearer(invalid)))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        }
        mvc.perform(get("/api/v1/accounts").header("Authorization", bearer(JwtFixture.operator())))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }
    @Test
    void validatesPersistsAndPreventsHorizontalEscalation() throws Exception {
        String alice = bearer(JwtFixture.customer("alice"));
        mvc.perform(post("/api/v1/accounts").header("Authorization", alice).contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest());
        var response = mvc.perform(post("/api/v1/accounts").header("Authorization", alice)
                .header("X-Correlation-ID", "smoke-123").contentType("application/json").content("{\"currency\": \"AZN\"}"))
                .andExpect(status().isCreated()).andExpect(header().string("X-Correlation-ID", "smoke-123"))
                .andReturn().getResponse();
        String id = mapper.readTree(response.getContentAsString()).get("id").asText();
        mvc.perform(get("/api/v1/accounts/" + id).header("Authorization", alice)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/accounts/" + id).header("Authorization", bearer(JwtFixture.customer("bob"))))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/accounts?customerId=" + java.util.UUID.randomUUID()).header("Authorization", alice))
                .andExpect(status().isBadRequest());
        String poisoned = "{\"currency\": \"AZN\"}";
        poisoned = poisoned.substring(0, poisoned.length() - 1) + ",\"customerId\":\"" + java.util.UUID.randomUUID() + "\"}";
        mvc.perform(post("/api/v1/accounts").header("Authorization", alice).contentType("application/json").content(poisoned))
                .andExpect(status().isBadRequest());
    }
    @Test
    void legacyAccountCannotBeClaimedUsingAnotherCanonicalCustomerId() throws Exception {
        var account = accounts.saveAndFlush(new Account(new CreateAccountRequest("AZN"), "legacy-alice", null, "MBLEGACY0000000001"));
        String path = "/internal/v1/accounts/" + account.getId() + "/ownership";
        String token = JwtFixture.service("card-service", "account-service", java.util.Set.of("internal:accounts:ownership"));
        mvc.perform(get(path).header("Authorization", bearer(token)).header(DelegatedCustomer.HEADER,bearer(JwtFixture.customer("bob")))).andExpect(status().isNotFound());
        mvc.perform(get(path).header("Authorization", bearer(token)).header(DelegatedCustomer.HEADER,bearer(JwtFixture.customer("legacy-alice")))).andExpect(status().isNoContent());
        org.junit.jupiter.api.Assertions.assertEquals(JwtFixture.customerId("legacy-alice"), accounts.findById(account.getId()).orElseThrow().getCustomerId());
    }
    @Test
    void internalOwnershipRequiresServiceAudienceScopeAndClientIdentity() throws Exception {
        var created = mvc.perform(post("/api/v1/accounts").header("Authorization", bearer(JwtFixture.customer("alice")))
                .contentType("application/json").content("{\"currency\":\"AZN\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse();
        String id = mapper.readTree(created.getContentAsString()).get("id").asText();
        String path = "/internal/v1/accounts/" + id + "/ownership";
        String token = JwtFixture.service("card-service", "account-service", java.util.Set.of("internal:accounts:ownership"));
        mvc.perform(get(path).header(DelegatedCustomer.HEADER,bearer(JwtFixture.customer("alice"))).header("Authorization", bearer(token))).andExpect(status().isNoContent());
        mvc.perform(get(path).header("Authorization", bearer(token)).header(DelegatedCustomer.HEADER,bearer(JwtFixture.customer("bob")))).andExpect(status().isNotFound());
        mvc.perform(get(path).header(DelegatedCustomer.HEADER,bearer(JwtFixture.customer("alice"))).header("Authorization", bearer(JwtFixture.customer("alice"))))
                .andExpect(status().isForbidden());
        mvc.perform(get(path).header(DelegatedCustomer.HEADER,bearer(JwtFixture.customer("alice"))).header("Authorization", bearer(JwtFixture.service("card-service", "account-service", java.util.Set.of()))))
                .andExpect(status().isForbidden());
        mvc.perform(get(path).header(DelegatedCustomer.HEADER,bearer(JwtFixture.customer("alice"))).header("Authorization", bearer(JwtFixture.service("loan-service", "account-service", java.util.Set.of("internal:accounts:ownership")))))
                .andExpect(status().isForbidden());
    }
    @Test
    void cardEligibilityRequiresDedicatedServiceScopeAndDerivesStoredOwner() throws Exception {
        String alice=bearer(JwtFixture.customer("alice"));
        var opened=mvc.perform(post("/api/v1/accounts").header("Authorization",alice).contentType("application/json").content("{\"currency\":\"AZN\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse();
        String id=mapper.readTree(opened.getContentAsString()).get("id").asText();
        String path="/internal/v1/accounts/"+id+"/card-eligibility";
        String scope="internal:accounts:cards:validate";
        mvc.perform(get(path).header("Authorization",alice)).andExpect(status().isForbidden());
        mvc.perform(get(path).header("Authorization",bearer(JwtFixture.service("transfer-service","account-service",java.util.Set.of(scope))))).andExpect(status().isForbidden());
        mvc.perform(get(path).header("Authorization",bearer(JwtFixture.service("card-service","account-service",java.util.Set.of("internal:accounts:ownership"))))).andExpect(status().isForbidden());
        mvc.perform(get(path).header("Authorization",bearer(JwtFixture.service("card-service","account-service",java.util.Set.of(scope)))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.accountId").value(id))
                .andExpect(jsonPath("$.customerId").value(JwtFixture.customerId("alice").toString())).andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test void delegatedAiCallerStillCannotReadAnotherCustomersAccount() throws Exception {
        String alice=bearer(JwtFixture.customer("alice")),bob=bearer(JwtFixture.customer("bob"));
        var created=mvc.perform(post("/api/v1/accounts").header("Authorization",alice).contentType("application/json").content("{\"currency\":\"AZN\"}")).andExpect(status().isCreated()).andReturn().getResponse();
        String id=mapper.readTree(created.getContentAsString()).get("id").asText();
        String service=bearer(JwtFixture.service("ai-orchestrator-service","account-service",java.util.Set.of("ai:accounts:read")));
        mvc.perform(get("/api/v1/accounts/"+id).header("Authorization",service).header("X-Customer-Authorization",alice)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/accounts/"+id).header("Authorization",service).header("X-Customer-Authorization",bob)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/accounts/"+id).header("Authorization",service)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/accounts/"+id+"?customerId="+java.util.UUID.randomUUID()).header("Authorization",service).header("X-Customer-Authorization",alice)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/accounts").header("Authorization",service).header("X-Customer-Authorization",alice).contentType("application/json").content("{\"currency\":\"AZN\"}")).andExpect(status().isForbidden());
    }
    @Test void aiTransferPreviewIsReadOnlyAndSourceOwnershipIsRequired() throws Exception {
        String alice=bearer(JwtFixture.customer("alice")),bob=bearer(JwtFixture.customer("bob"));
        String source=mapper.readTree(mvc.perform(post("/api/v1/accounts").header("Authorization",alice).contentType("application/json").content("{\"currency\":\"AZN\"}")).andReturn().getResponse().getContentAsString()).get("id").asText();
        String destination=mapper.readTree(mvc.perform(post("/api/v1/accounts").header("Authorization",bob).contentType("application/json").content("{\"currency\":\"AZN\"}")).andReturn().getResponse().getContentAsString()).get("id").asText();
        String service=bearer(JwtFixture.service("ai-orchestrator-service","account-service",java.util.Set.of("ai:transfers:preview")));
        var body=java.util.Map.of("sourceAccountId",source,"destinationAccountId",destination,"amount","1.00","currency","AZN");
        mvc.perform(post("/api/v1/accounts/transfer-preview").header("Authorization",service).header("X-Customer-Authorization",alice).contentType("application/json").content(mapper.writeValueAsString(body))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ADVISORY_ONLY")).andExpect(jsonPath("$.sufficientFunds").value(false));
        mvc.perform(post("/api/v1/accounts/transfer-preview").header("Authorization",service).header("X-Customer-Authorization",bob).contentType("application/json").content(mapper.writeValueAsString(body))).andExpect(status().isNotFound());
        org.junit.jupiter.api.Assertions.assertEquals(0,accounts.findById(java.util.UUID.fromString(source)).orElseThrow().getBalance().signum());
    }
    @Test void recipientResolutionIsAuthorizedMaskedAndDoesNotDiscloseCustomerNames() throws Exception {
        String alice=bearer(JwtFixture.customer("alice")),bob=bearer(JwtFixture.customer("bob"));
        var account=mapper.readTree(mvc.perform(post("/api/v1/accounts").header("Authorization",bob).contentType("application/json").content("{\"currency\":\"AZN\"}")).andReturn().getResponse().getContentAsString());
        String service=bearer(JwtFixture.service("ai-orchestrator-service","account-service",java.util.Set.of("ai:transfers:preview")));
        for(String identifier:java.util.List.of(account.get("id").asText(),account.get("accountNumber").asText()))
            mvc.perform(post("/api/v1/accounts/transfer-preview/recipient").header("Authorization",service).header("X-Customer-Authorization",alice).contentType("application/json").content(mapper.writeValueAsString(java.util.Map.of("identifier",identifier))))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.accountId").value(account.get("id").asText()))
                    .andExpect(jsonPath("$.maskedAccountNumber").value("**** "+account.get("accountNumber").asText().substring(account.get("accountNumber").asText().length()-4)))
                    .andExpect(jsonPath("$.recipientName").doesNotExist()).andExpect(jsonPath("$.customerId").doesNotExist()).andExpect(jsonPath("$.accountNumber").doesNotExist());
        mvc.perform(post("/api/v1/accounts/transfer-preview/recipient").header("Authorization",service).contentType("application/json").content("{\"identifier\":\"missing\"}")).andExpect(status().isUnauthorized());
    }
}
