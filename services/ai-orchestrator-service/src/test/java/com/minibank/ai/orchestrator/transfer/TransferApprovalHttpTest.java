package com.minibank.ai.orchestrator.transfer;

import java.util.*;
import java.math.BigDecimal;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import com.minibank.security.testing.JwtFixture;
import com.minibank.ai.tools.*;
import com.minibank.ai.BankingContracts.*;
import com.minibank.ai.orchestrator.graph.GraphSessionStore;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:ai07-http;MODE=PostgreSQL;DB_CLOSE_DELAY=-1","spring.datasource.username=sa","spring.datasource.password=",
        "spring.security.oauth2.resourceserver.jwt.issuer-uri=http://issuer.invalid/realms/minibank","spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://issuer.invalid/certs",
        "AI_BANKING_TOOLS_ENABLED=true","AI_TOOLS_CLIENT_SECRET=test-only"})
@AutoConfigureMockMvc @Import(TransferApprovalHttpTest.Keys.class)
class TransferApprovalHttpTest {
    @TestConfiguration static class Keys {@Bean @Primary JwtDecoder fixtureDecoder(){return JwtFixture.decoder("ai-orchestrator-service");}}
    @Autowired MockMvc mvc;@Autowired PendingTransferStore store;@Autowired GraphSessionStore sessions;@Autowired JdbcTemplate jdbc;
    @MockitoBean dev.langchain4j.model.chat.ChatModel model;
    @MockitoBean BankingApiClient api;
    UUID customer,session;PendingTransfer action;
    String alice(){return "Bearer "+JwtFixture.customer("alice");}
    @BeforeEach void setup(){
        jdbc.update("delete from ai_transfer_action_audit");jdbc.update("delete from ai_pending_transfers");jdbc.update("delete from ai_chat_messages");jdbc.update("delete from ai_graph_sessions");
        customer=JwtFixture.customerId("alice");session=sessions.open(null,"alice",customer).id();
        action=store.prepare(session,"alice",customer,new TransferInput(UUID.randomUUID(),UUID.randomUUID(),new BigDecimal("1.00"),"AZN"),"","**** 1234","**** 5678");
        when(api.identity(any(),any())).thenAnswer(c->new BankingApiClient.Identity(((org.springframework.security.oauth2.jwt.Jwt)c.getArgument(0)).getSubject(),customer));
    }
    @Test void rejectsAnonymousForgedServiceAndWrongOwnerConfirmations() throws Exception {
        String url="/api/v1/ai/transfers/"+action.id()+"/confirm";
        mvc.perform(post(url).contentType("application/json").content("{\"confirmed\":true}")).andExpect(status().isUnauthorized());
        mvc.perform(post(url).header("Authorization","Bearer broken").contentType("application/json").content("{\"confirmed\":true}")).andExpect(status().isUnauthorized());
        mvc.perform(post(url).header("Authorization","Bearer "+JwtFixture.service("ai-orchestrator-service","ai-orchestrator-service",Set.of("ai:transfers:create"))).contentType("application/json").content("{\"confirmed\":true}")).andExpect(status().isForbidden());
        mvc.perform(post(url).header("Authorization","Bearer "+JwtFixture.customer("bob")).contentType("application/json").content("{\"confirmed\":true}")).andExpect(status().isNotFound());
        verify(api,never()).executeTransfer(any(),any(),any());
    }
    @Test void requiresExplicitConfirmationRejectsInjectedPayloadAndGetCannotExecute() throws Exception {
        String url="/api/v1/ai/transfers/"+action.id();
        mvc.perform(get(url).header("Authorization",alice())).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PREPARED")).andExpect(jsonPath("$.destination").value("**** 5678")).andExpect(jsonPath("$.destinationAccountId").doesNotExist());
        mvc.perform(get(url+"/confirm").header("Authorization",alice())).andExpect(status().isForbidden());
        for(String body:List.of("{}","{\"confirmed\":false}","{\"confirmed\":true,\"amount\":\"999\"}","{\"confirmed\":true,\"userId\":\"alice\"}"))
            mvc.perform(post(url+"/confirm").header("Authorization",alice()).contentType("application/json").content(body)).andExpect(status().isBadRequest());
        verify(api,never()).executeTransfer(any(),any(),any());
    }
    @Test void authenticatedConfirmationReturnsRealReceiptAndReplayDoesNotPostAgain() throws Exception {
        when(api.account(any(),eq(action.sourceAccountId()))).thenReturn(new Balance(action.sourceAccountId(),"AZN",BigDecimal.TEN,"ACTIVE","**** 1234"));
        when(api.resolveRecipient(any(),any())).thenReturn(new Recipient(action.destinationAccountId(),"**** 5678","AZN"));
        when(api.preview(any(),any())).thenReturn(new TransferPreview(action.sourceAccountId(),action.destinationAccountId(),action.amount(),"AZN",true,"ADVISORY_ONLY"));
        UUID transfer=UUID.randomUUID(),operation=UUID.randomUUID();
        when(api.executeTransfer(any(),any(),eq(action.idempotencyKey()))).thenReturn(new TransferReceipt(transfer,operation,action.sourceAccountId(),action.destinationAccountId(),action.amount(),"AZN","COMPLETED","MBT-receipt",null,customer,action.idempotencyKey()));
        String url="/api/v1/ai/transfers/"+action.id()+"/confirm";
        for(int i=0;i<2;i++)mvc.perform(post(url).header("Authorization",alice()).contentType("application/json").content("{\"confirmed\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED")).andExpect(jsonPath("$.transferId").value(transfer.toString())).andExpect(jsonPath("$.operationId").value(operation.toString()));
        verify(api,times(1)).executeTransfer(any(),any(),eq(action.idempotencyKey()));
    }
}
