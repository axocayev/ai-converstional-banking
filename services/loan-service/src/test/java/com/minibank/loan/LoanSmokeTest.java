package com.minibank.loan;

import java.util.*;
import java.time.Instant;
import com.minibank.foundation.*;
import com.minibank.security.testing.JwtFixture;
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

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @Import(LoanSmokeTest.Keys.class)
class LoanSmokeTest {
    @TestConfiguration static class Keys { @Bean @Primary JwtDecoder fixtureDecoder() {return JwtFixture.decoder("loan-service");} }
    @Autowired MockMvc mvc;@Autowired ObjectMapper mapper;@Autowired JdbcTemplate jdbc;
    @MockitoBean CustomerIdentityResolver identities;@MockitoBean CustomerEligibilityClient eligibility;@MockitoBean LoanAccountClient accounts;
    static final UUID ACCOUNT=UUID.fromString("11111111-1111-4111-8111-111111111111");
    static final String BODY="{\"productId\":\"70000000-0000-4000-8000-000000000001\",\"disbursementAccountId\":\"11111111-1111-4111-8111-111111111111\",\"amount\":\"1000.00\",\"termMonths\":12}";
    final Map<UUID,LoanAccountClient.Outcome> receipts=new HashMap<>();
    String bearer(String token) {return "Bearer "+token;}
    String alice() {return bearer(JwtFixture.customer("alice"));}
    String admin() {return bearer(JwtFixture.token("admin","ADMIN",Set.of("loans:approve","customers:read"),Set.of("loans:approve","customers:read"),"minibank-api","internet-banking",Instant.now().plusSeconds(300)));}
    @BeforeEach void reset() {
        jdbc.update("delete from loan_decision_audit");jdbc.update("delete from loans");jdbc.update("delete from loan_applications");jdbc.update("delete from loan_submission_locks");jdbc.update("update loan_products set active=true");receipts.clear();
        when(identities.resolve(anyString())).thenAnswer(c -> JwtFixture.customerId(c.getArgument(0)));
        when(accounts.eligibility(any())).thenAnswer(c -> new LoanAccountClient.Eligibility(c.getArgument(0),JwtFixture.customerId("alice"),"AZN","ACTIVE"));
        when(accounts.outcome(any())).thenAnswer(c -> Optional.ofNullable(receipts.get(c.getArgument(0))));
        doAnswer(c -> {DisbursementWork w=c.getArgument(0);var op=new LoanAccountClient.Operation(w.operationId(),w.applicationId(),"LOAN_DISBURSEMENT","POSTED",Instant.now(),List.of(new LoanAccountClient.Entry(w.accountId(),"CREDIT",w.amount(),w.currency())));receipts.put(w.operationId(),new LoanAccountClient.Outcome(w.operationId(),w.applicationId(),"POSTED",null,null,null,op));return null;}).when(accounts).post(any());
    }
    String submit() throws Exception {
        var r=mvc.perform(post("/api/v1/loans/applications").header("Authorization",alice()).header("Idempotency-Key",UUID.randomUUID().toString()).contentType("application/json").content(BODY))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.monthlyPayment").value("88.85")).andReturn().getResponse();return mapper.readTree(r.getContentAsString()).get("id").asText();
    }
    @Test void rejectsMissingInvalidExpiredAudienceAndWrongRole() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());mvc.perform(get("/api/v1/loans")).andExpect(status().isUnauthorized());
        for(String token:List.of("broken",JwtFixture.token("alice","CUSTOMER",JwtFixture.CUSTOMER_PERMISSIONS,JwtFixture.CUSTOMER_PERMISSIONS,"minibank-api","internet-banking",Instant.now().minusSeconds(300)),JwtFixture.token("alice","CUSTOMER",JwtFixture.CUSTOMER_PERMISSIONS,JwtFixture.CUSTOMER_PERMISSIONS,"wrong-audience","internet-banking",Instant.now().plusSeconds(300))))
            mvc.perform(get("/api/v1/loans").header("Authorization",bearer(token))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/loans").header("Authorization",admin())).andExpect(status().isForbidden());
    }
    @Test void catalogApplicationHistoryLoansAndAuditArePaginatedAndOwned() throws Exception {
        mvc.perform(get("/api/v1/loans/products?size=1").header("Authorization",alice())).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2));String id=submit();
        mvc.perform(get("/api/v1/loans/applications/"+id).header("Authorization",bearer(JwtFixture.customer("bob")))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/loans/applications?customerId="+UUID.randomUUID()).header("Authorization",alice())).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/loans/applications?size=101").header("Authorization",alice())).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/loans/applications").header("Authorization",alice())).andExpect(jsonPath("$.items[0].id").value(id));
        mvc.perform(get("/api/v1/loans/applications/"+id+"/audit").header("Authorization",alice())).andExpect(jsonPath("$.totalElements").value(1));
    }
    @Test void operatorAndAdminCanApproveButReviewScopeOrCustomerCannot() throws Exception {
        String id=submit(),path="/api/v1/loans/applications/"+id+"/approve";
        mvc.perform(post(path).header("Authorization",alice())).andExpect(status().isForbidden());
        String review=JwtFixture.token("operator","BANK_OPERATOR",JwtFixture.OPERATOR_PERMISSIONS,Set.of("applications:review"),"minibank-api","internet-banking",Instant.now().plusSeconds(300));
        mvc.perform(post(path).header("Authorization",bearer(review))).andExpect(status().isForbidden());
        mvc.perform(post(path).header("Authorization",admin())).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DISBURSED"));
        mvc.perform(post(path).header("Authorization",bearer(JwtFixture.operator()))).andExpect(status().isOk());
        mvc.perform(get("/api/v1/loans").header("Authorization",alice())).andExpect(jsonPath("$.items[0].remainingPrincipal").value("1000.00"));
        mvc.perform(get("/api/v1/loans/applications/"+id+"/audit").header("Authorization",admin())).andExpect(jsonPath("$.totalElements").value(3));
    }
    @Test void invalidApplicationsUnknownFieldsAndForeignAccountAreRejected() throws Exception {
        for(String body:List.of("{}",BODY.replace("1000.00","0.001"),BODY.replace("\"termMonths\":12","\"termMonths\":12.5"),BODY.replace("}",",\"customerId\":\""+UUID.randomUUID()+"\"}")))
            mvc.perform(post("/api/v1/loans/applications").header("Authorization",alice()).header("Idempotency-Key","invalid").contentType("application/json").content(body)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/loans/applications").header("Authorization",alice()).contentType("application/json").content(BODY)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/loans/applications").header("Authorization",alice()).header("Idempotency-Key","range").contentType("application/json").content(BODY.replace("1000.00","1.00"))).andExpect(status().isUnprocessableEntity());
        when(accounts.eligibility(ACCOUNT)).thenReturn(new LoanAccountClient.Eligibility(ACCOUNT,JwtFixture.customerId("bob"),"AZN","ACTIVE"));
        mvc.perform(post("/api/v1/loans/applications").header("Authorization",alice()).header("Idempotency-Key","foreign").contentType("application/json").content(BODY)).andExpect(status().isNotFound());
    }
    @Test void rejectingApplicationRecordsReasonAndPreventsApproval() throws Exception {
        String id=submit();mvc.perform(post("/api/v1/loans/applications/"+id+"/reject").header("Authorization",admin()).contentType("application/json").content("{\"reason\":\"Simulated rejection\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));
        mvc.perform(post("/api/v1/loans/applications/"+id+"/approve").header("Authorization",admin())).andExpect(status().isConflict());
    }
}
