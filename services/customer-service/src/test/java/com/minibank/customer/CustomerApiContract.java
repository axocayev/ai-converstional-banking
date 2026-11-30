package com.minibank.customer;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import com.minibank.security.testing.JwtFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.JsonNode;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(CustomerApiContract.Keys.class)
abstract class CustomerApiContract {
    @TestConfiguration
    static class Keys { @Bean @Primary JwtDecoder fixtureDecoder() { return JwtFixture.decoder("customer-service"); } }
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired CustomerRepository customers;
    @Autowired CustomerIdentityRepository identities;
    @Autowired CustomerStatusChangeRepository changes;
    @BeforeEach void clean() { changes.deleteAll(); customers.deleteAll(); identities.deleteAll(); }
    String bearer(String token) { return "Bearer " + token; }
    String alice() { return bearer(JwtFixture.customer("alice")); }
    String operator() { return bearer(JwtFixture.operator()); }
    String operator(String id) { return bearer(JwtFixture.operator(UUID.fromString(id))); }
    String internal(String scope) { return bearer(JwtFixture.service("account-service", "customer-service", Set.of(scope))); }
    JsonNode register(String subject) throws Exception {
        return mapper.readTree(mvc.perform(post("/api/v1/customers").header("Authorization", bearer(JwtFixture.customer(subject)))
                .contentType("application/json").content(mapper.writeValueAsString(new CreateCustomerRequest("Ada", "Lovelace", subject + "@example.test", "+994500000001"))))
                .andExpect(status().isCreated()).andExpect(header().string("Location", "/api/v1/customers/me")).andReturn().getResponse().getContentAsString());
    }
    @Test void missingProfileIs404ButCurrentIdentityRemainsAvailable() throws Exception {
        mvc.perform(get("/api/v1/customers/me").header("Authorization", alice())).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CUSTOMER_NOT_FOUND"));
        mvc.perform(get("/api/v1/me").header("Authorization", alice())).andExpect(status().isOk()).andExpect(jsonPath("$.customerId").isNotEmpty());
    }
    @Test void authenticationAndAuthorizationAreDistinct() throws Exception {
        mvc.perform(get("/api/v1/customers/me")).andExpect(status().isUnauthorized());
        String expired = JwtFixture.token("alice", "CUSTOMER", Set.of(), Set.of(), "minibank-api", "internet-banking", Instant.now().minusSeconds(300));
        String wrongAudience = JwtFixture.token("alice", "CUSTOMER", Set.of(), Set.of(), "wrong-api", "internet-banking", Instant.now().plusSeconds(300));
        for (String token : List.of("malformed", expired, wrongAudience)) mvc.perform(get("/api/v1/customers/me").header("Authorization", bearer(token))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/customers/me").header("Authorization", operator())).andExpect(status().isForbidden());
    }
    @Test void registrationAndSelfReadUseCanonicalUuid() throws Exception {
        var created = register("alice"); UUID.fromString(created.get("id").asText());
        assertTrue(created.get("customerNumber").asText().matches("MB[0-9]{10,19}"));
        mvc.perform(get("/api/v1/customers/me").header("Authorization", alice())).andExpect(status().isOk())
                .andExpect(jsonPath("$.keycloakUserId").value("alice")).andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.id").value(created.get("id").asText()));
        mvc.perform(get("/api/v1/me").header("Authorization", alice())).andExpect(jsonPath("$.customerId").value(created.get("id").asText()));
        mvc.perform(post("/api/v1/customers").header("Authorization", alice()).contentType("application/json")
                .content("{\"firstName\":\"Duplicate\",\"lastName\":\"Profile\",\"email\":\"different@example.test\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CUSTOMER_ALREADY_EXISTS"));
    }
    @Test void partialPatchPreservesIdentityAndChecksVersion() throws Exception {
        var created = register("alice");
        mvc.perform(patch("/api/v1/customers/me").header("Authorization", alice()).contentType("application/json")
                .content("{\"firstName\":\"Grace\",\"version\":0}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.firstName").value("Grace"))
                .andExpect(jsonPath("$.lastName").value("Lovelace")).andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.customerNumber").value(created.get("customerNumber").asText()))
                .andExpect(jsonPath("$.createdAt").value(created.get("createdAt").asText()));
        mvc.perform(patch("/api/v1/customers/me").header("Authorization", alice()).contentType("application/json")
                .content("{\"firstName\":\"Stale\",\"version\":0}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CUSTOMER_VERSION_CONFLICT"));
    }
    @Test void rejectsInvalidNamesEmailPhoneAndEmptyPatches() throws Exception {
        register("alice");
        for (String body : List.of("{\"firstName\":\" \",\"version\":0}", "{\"email\":\"bad\",\"version\":0}",
                "{\"phone\":\"123\",\"version\":0}", "{\"version\":0}", "{\"firstName\":\"Grace\"}")) {
            mvc.perform(patch("/api/v1/customers/me").header("Authorization", alice()).contentType("application/json").content(body)).andExpect(status().isBadRequest());
        }
    }
    @Test void cannotSubmitOwnershipOrImmutableFields() throws Exception {
        var alice = register("alice"); var bob = register("bob");
        for (String field : List.of("id", "customerId", "keycloakUserId", "customerNumber", "status", "createdAt")) {
            String body = mapper.writeValueAsString(java.util.Map.of("firstName", "Injected", "version", 0, field, bob.get("id").asText()));
            mvc.perform(patch("/api/v1/customers/me").header("Authorization", alice()).contentType("application/json").content(body)).andExpect(status().isBadRequest());
        }
        mvc.perform(get("/api/v1/customers/me?customerId=" + bob.get("id").asText()).header("Authorization", alice())).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/customers/me").header("Authorization", alice()).header("X-Customer-ID", bob.get("id").asText()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(alice.get("id").asText()));
        mvc.perform(get("/api/v1/customers/" + bob.get("id").asText()).header("Authorization", alice())).andExpect(status().isForbidden());
    }
    @Test void operatorReadRequiresRoleClientPermissionAndScope() throws Exception {
        var profile = register("alice"); String url = "/api/v1/customers/" + profile.get("id").asText();
        mvc.perform(get(url).header("Authorization", operator(profile.get("id").asText()))).andExpect(status().isOk());
        for (String token : List.of(
                JwtFixture.token("op", "BANK_OPERATOR", Set.of("customers:read"), Set.of(), "minibank-api", "internet-banking", Instant.now().plusSeconds(300)),
                JwtFixture.token("op", "BANK_OPERATOR", Set.of(), Set.of("customers:read"), "minibank-api", "internet-banking", Instant.now().plusSeconds(300)))) {
            mvc.perform(get(url).header("Authorization", bearer(token))).andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/v1/customers/" + UUID.randomUUID()).header("Authorization", operator())).andExpect(status().isForbidden());
    }
    @Test void operatorSearchIsPagedAndRestrictedToAssignedCustomers() throws Exception {
        var aliceProfile=register("alice");register("bob");
        String scoped=operator(aliceProfile.get("id").asText());
        mvc.perform(get("/api/v1/customers/search?q=example.test&size=10").header("Authorization",scoped))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(aliceProfile.get("id").asText()));
        mvc.perform(get("/api/v1/customers/search?q=example.test&size=10").header("Authorization",operator()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/v1/customers/search?q=a").header("Authorization",scoped)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/customers/search?q=example.test").header("Authorization",alice())).andExpect(status().isForbidden());
        mvc.perform(patch("/api/v1/customers/"+aliceProfile.get("id").asText()+"/status")
                .header("Authorization",bearer(JwtFixture.operator(UUID.randomUUID())))
                .contentType("application/json").content("{\"status\":\"BLOCKED\",\"reason\":\"Out of scope\",\"version\":0}"))
                .andExpect(status().isForbidden());
        assertEquals(0,changes.count());
    }
    @Test void blockIsAuditedAndDisablesProfileEditsAndFinancialIdentityResolution() throws Exception {
        var profile = register("alice"); String url = "/api/v1/customers/" + profile.get("id").asText() + "/status";
        String body = "{\"status\":\"BLOCKED\",\"reason\":\"Compliance review\",\"version\":0}";
        mvc.perform(patch(url).header("Authorization", alice()).contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(patch(url).header("Authorization", operator(profile.get("id").asText())).contentType("application/json").content(body)).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        assertEquals(1, changes.count());
        mvc.perform(get("/api/v1/customers/me").header("Authorization", alice())).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("BLOCKED"));
        mvc.perform(patch("/api/v1/customers/me").header("Authorization", alice()).contentType("application/json").content("{\"firstName\":\"Edit\",\"version\":1}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CUSTOMER_BLOCKED"));
        mvc.perform(get("/internal/v1/customer-identities/resolve?subject=alice").header("Authorization", internal("internal:customers:resolve")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CUSTOMER_BLOCKED"));
        mvc.perform(get("/api/v1/me").header("Authorization", alice())).andExpect(status().isOk());
        mvc.perform(patch(url).header("Authorization", operator(profile.get("id").asText())).contentType("application/json").content("{\"status\":\"ACTIVE\",\"reason\":\"Review complete\",\"version\":1}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
        assertEquals(2, changes.count());
    }
    @Test void eligibilityRequiresScopedAllowlistedServiceAndHidesMissingIds() throws Exception {
        var profile = register("alice"); String url = "/internal/v1/customers/" + profile.get("id").asText() + "/eligibility";
        mvc.perform(get(url).header("Authorization", internal("internal:customers:eligibility"))).andExpect(status().isOk()).andExpect(jsonPath("$.eligible").value(true));
        mvc.perform(get(url).header("Authorization", alice())).andExpect(status().isForbidden());
        mvc.perform(get(url).header("Authorization", internal("internal:customers:resolve"))).andExpect(status().isForbidden());
        mvc.perform(get(url).header("Authorization", bearer(JwtFixture.service("unknown-service", "customer-service", Set.of("internal:customers:eligibility")))))
                .andExpect(status().isForbidden());
        mvc.perform(get(url).header("Authorization", bearer(JwtFixture.service("account-service", "account-service", Set.of("internal:customers:eligibility")))))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/internal/v1/customers/" + UUID.randomUUID() + "/eligibility").header("Authorization", internal("internal:customers:eligibility")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CUSTOMER_NOT_FOUND"));
        mvc.perform(patch("/api/v1/customers/" + profile.get("id").asText() + "/status").header("Authorization", operator(profile.get("id").asText())).contentType("application/json")
                .content("{\"status\":\"BLOCKED\",\"reason\":\"Review\",\"version\":0}")).andExpect(status().isOk());
        mvc.perform(get(url).header("Authorization", internal("internal:customers:eligibility"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.eligible").value(false)).andExpect(jsonPath("$.reason").value("CUSTOMER_BLOCKED"));
    }
    @Test void emailUniquenessIsNormalizedAndDoesNotAlterIdentity() throws Exception {
        register("alice"); var bob = register("bob");
        mvc.perform(patch("/api/v1/customers/me").header("Authorization", bearer(JwtFixture.customer("bob"))).contentType("application/json")
                .content("{\"email\":\"ALICE@example.test\",\"version\":0}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CUSTOMER_EMAIL_IN_USE"));
        mvc.perform(get("/api/v1/customers/me").header("Authorization", bearer(JwtFixture.customer("bob"))))
                .andExpect(jsonPath("$.id").value(bob.get("id").asText())).andExpect(jsonPath("$.email").value("bob@example.test"));
    }
    @Test void readOnlyOperatorCannotManageCustomerStatus() throws Exception {
        var profile = register("alice");
        String token = JwtFixture.token("op", "BANK_OPERATOR", Set.of("customers:read", "customers:manage"), Set.of("customers:read"),
                "minibank-api", "internet-banking", Instant.now().plusSeconds(300));
        mvc.perform(patch("/api/v1/customers/" + profile.get("id").asText() + "/status").header("Authorization", bearer(token))
                .contentType("application/json").content("{\"status\":\"BLOCKED\",\"reason\":\"Review\",\"version\":0}"))
                .andExpect(status().isForbidden());
        assertEquals(0, changes.count());
    }
}
