package com.minibank.ai.orchestrator;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import com.minibank.security.testing.JwtFixture;
import com.minibank.ai.orchestrator.graph.TrustedIdentityResolver;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Tag("postgres") @AutoConfigureMockMvc @Import(AnswerFeedbackPostgresTest.Keys.class)
@SpringBootTest(properties={"spring.security.oauth2.resourceserver.jwt.issuer-uri=http://issuer.invalid","spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://issuer.invalid/certs"})
class AnswerFeedbackPostgresTest {
    static org.testcontainers.postgresql.PostgreSQLContainer postgres;
    @DynamicPropertySource static void database(DynamicPropertyRegistry properties){
        postgres=new org.testcontainers.postgresql.PostgreSQLContainer("postgres:17.6-alpine").withDatabaseName("feedback_test");postgres.start();
        properties.add("spring.datasource.url",postgres::getJdbcUrl);properties.add("spring.datasource.username",postgres::getUsername);properties.add("spring.datasource.password",postgres::getPassword);
    }
    @AfterAll static void stop(){if(postgres!=null)postgres.stop();}
    @TestConfiguration static class Keys {@Bean @Primary JwtDecoder fixtureDecoder(){return JwtFixture.decoder("ai-orchestrator-service");}}
    @Autowired JdbcTemplate jdbc;@Autowired MockMvc mvc;@Autowired AnswerFeedbackController controller;
    @MockitoBean dev.langchain4j.model.chat.ChatModel model;
    @MockitoBean TrustedIdentityResolver identities;
    UUID session,answer,userMessage;
    Jwt jwt(String who){return JwtFixture.decoder("ai-orchestrator-service").decode(JwtFixture.token(who,"CUSTOMER",Set.of("knowledge:read"),Set.of("knowledge:read"),"minibank-api","internet-banking",Instant.now().plusSeconds(300)));}
    String auth(String who){return "Bearer "+jwt(who).getTokenValue();}
    @BeforeEach void data(){
        jdbc.update("delete from ai_answer_feedback");jdbc.update("delete from ai_answer_verification");jdbc.update("delete from ai_chat_messages");jdbc.update("delete from ai_graph_sessions");
        when(identities.customerId(any())).thenAnswer(call->JwtFixture.customerId(((Jwt)call.getArgument(0)).getSubject()));
        session=UUID.randomUUID();answer=UUID.randomUUID();userMessage=UUID.randomUUID();
        jdbc.update("insert into ai_graph_sessions(id,authenticated_subject,customer_id,conversation_summary,updated_at) values(?,'alice',?,'',CURRENT_TIMESTAMP)",session,JwtFixture.customerId("alice"));
        jdbc.update("insert into ai_chat_messages(id,session_id,role,content,created_at,sequence) values(?,?,'USER','Synthetic question',CURRENT_TIMESTAMP,0)",userMessage,session);
        jdbc.update("insert into ai_chat_messages(id,session_id,role,content,created_at,sequence) values(?,?,'ASSISTANT','Retrieval notice',CURRENT_TIMESTAMP,1)",answer,session);
        jdbc.update("insert into ai_answer_verification(message_id,status,code,attempts,document_id,document_version,evidence_checksum) values(?,'VERIFIED','VERIFIED',1,?,2,?)",answer,UUID.randomUUID(),"a".repeat(64));
    }
    @Test void ownerVotePersistsReplayUpdatesOneRowAndHistoryRestoresIt()throws Exception{
        String path="/api/v1/ai/messages/"+answer+"/feedback";
        for(int i=0;i<2;i++)mvc.perform(put(path).header("Authorization",auth("alice")).contentType("application/json").content("{\"helpful\":false,\"reason\":\"INCOMPLETE\"}")).andExpect(status().isOk());
        assertEquals(1,jdbc.queryForObject("select count(*) from ai_answer_feedback",Integer.class));
        mvc.perform(put(path).header("Authorization",auth("alice")).contentType("application/json").content("{\"helpful\":true}")).andExpect(status().isOk());
        assertTrue(jdbc.queryForObject("select helpful from ai_answer_feedback",Boolean.class));assertNull(jdbc.queryForObject("select reason from ai_answer_feedback",String.class));
        mvc.perform(get("/api/v1/ai/sessions/"+session+"/messages").header("Authorization",auth("alice"))).andExpect(status().isOk()).andExpect(jsonPath("$[1].helpful").value(true)).andExpect(jsonPath("$[1].verification.status").value("VERIFIED"));
    }
    @Test void otherCustomerUserMessagesAndUnknownIdsCannotReceiveVotes()throws Exception{
        for(UUID id:List.of(answer,userMessage,UUID.randomUUID()))mvc.perform(put("/api/v1/ai/messages/"+id+"/feedback").header("Authorization",auth("bob")).contentType("application/json").content("{\"helpful\":true}")).andExpect(status().isNotFound());
        mvc.perform(put("/api/v1/ai/messages/"+userMessage+"/feedback").header("Authorization",auth("alice")).contentType("application/json").content("{\"helpful\":true}")).andExpect(status().isNotFound());assertEquals(0,jdbc.queryForObject("select count(*) from ai_answer_feedback",Integer.class));
    }
    @Test void concurrentVotesAreBoundToOneOwnedAnswer()throws Exception{
        try(var executor=Executors.newFixedThreadPool(4)){
            var tasks=new ArrayList<Future<?>>();for(int i=0;i<8;i++)tasks.add(executor.submit(()->controller.vote(answer,new AnswerFeedbackController.Vote(false,AnswerFeedbackController.Reason.NOT_RELEVANT),jwt("alice"))));for(var task:tasks)task.get();
        }
        assertEquals(1,jdbc.queryForObject("select count(*) from ai_answer_feedback",Integer.class));assertEquals("NOT_RELEVANT",jdbc.queryForObject("select reason from ai_answer_feedback",String.class));assertEquals(0,jdbc.queryForObject("select count(*) from ai_pending_transfers",Integer.class));
    }
    @Test void adminReviewShowsEvidenceMetadataAndCountsWithoutMessagesOrIdentity()throws Exception{
        controller.vote(answer,new AnswerFeedbackController.Vote(false,AnswerFeedbackController.Reason.INCOMPLETE),jwt("alice"));
        String admin=JwtFixture.token("admin","ADMIN",Set.of("knowledge:manage"),Set.of("knowledge:manage"),"minibank-api","internet-banking",Instant.now().plusSeconds(300));
        mvc.perform(get("/api/v1/ai/feedback/summary").header("Authorization","Bearer "+admin)).andExpect(status().isOk()).andExpect(jsonPath("$[0].count").value(1)).andExpect(jsonPath("$[0].helpful").value(false)).andExpect(jsonPath("$[0].documentId").isString()).andExpect(jsonPath("$[0].subject").doesNotExist()).andExpect(jsonPath("$[0].question").doesNotExist()).andExpect(jsonPath("$[0].answer").doesNotExist());
    }
    @Test void databaseRejectsVerifiedRecordsWithoutTheirSourceVersionOrIdentity(){
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("update ai_answer_verification set document_version=null where message_id=?",answer));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("update ai_answer_verification set document_id=null where message_id=?",answer));
        assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("update ai_answer_verification set attempts=0 where message_id=?",answer));
    }
}
