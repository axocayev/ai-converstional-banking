package com.minibank.ai.orchestrator;

import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import com.minibank.security.testing.JwtFixture;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:feedback-http;MODE=PostgreSQL;DB_CLOSE_DELAY=-1","spring.datasource.username=sa","spring.datasource.password=","spring.security.oauth2.resourceserver.jwt.issuer-uri=http://issuer.invalid","spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://issuer.invalid/certs"})
@AutoConfigureMockMvc @Import(AnswerFeedbackHttpTest.Keys.class)
class AnswerFeedbackHttpTest {
    @TestConfiguration static class Keys {@Bean @Primary JwtDecoder fixtureDecoder(){return JwtFixture.decoder("ai-orchestrator-service");}}
    @Autowired MockMvc mvc;
    @MockitoBean dev.langchain4j.model.chat.ChatModel model;
    String customer(){return "Bearer "+JwtFixture.token("alice","CUSTOMER",Set.of("knowledge:read"),Set.of("knowledge:read"),"minibank-api","internet-banking",Instant.now().plusSeconds(300));}
    @Test void feedbackRequiresHumanCustomerPermissionAndScope()throws Exception{
        String path="/api/v1/ai/messages/"+UUID.randomUUID()+"/feedback";
        mvc.perform(put(path).contentType("application/json").content("{\"helpful\":true}")).andExpect(status().isUnauthorized());
        for(String token:List.of(JwtFixture.customer("alice"),JwtFixture.service("ai-orchestrator-service","ai-orchestrator-service",Set.of("knowledge:read"))))
            mvc.perform(put(path).header("Authorization","Bearer "+token).contentType("application/json").content("{\"helpful\":true}")).andExpect(status().isForbidden());
    }
    @Test void rejectsForgedMetadataCorrectionsAndIncompleteVotes()throws Exception{
        for(String body:List.of("{}","{\"helpful\":false}","{\"helpful\":true,\"reason\":\"INCORRECT\"}","{\"helpful\":false,\"reason\":\"RUN_TRANSFER\"}","{\"helpful\":true,\"documentId\":\"forged\"}","{\"helpful\":true,\"confirmed\":true}"))
            mvc.perform(put("/api/v1/ai/messages/"+UUID.randomUUID()+"/feedback").header("Authorization",customer()).contentType("application/json").content(body)).andExpect(status().isBadRequest());
    }
    @Test void customersCannotReadAggregateReviewData()throws Exception{
        mvc.perform(get("/api/v1/ai/feedback/summary").header("Authorization",customer())).andExpect(status().isForbidden());
        String admin=JwtFixture.token("admin","ADMIN",Set.of("knowledge:manage"),Set.of("knowledge:manage"),"minibank-api","internet-banking",Instant.now().plusSeconds(300));
        mvc.perform(get("/api/v1/ai/feedback/summary").header("Authorization","Bearer "+admin)).andExpect(status().isOk()).andExpect(content().json("[]"));
    }
}
