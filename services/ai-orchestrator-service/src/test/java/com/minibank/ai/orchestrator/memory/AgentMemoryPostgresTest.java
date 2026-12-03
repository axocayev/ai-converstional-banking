package com.minibank.ai.orchestrator.memory;

import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import com.minibank.ai.orchestrator.graph.*;
import com.minibank.ai.orchestrator.memory.MemoryStore.*;
import com.minibank.security.testing.JwtFixture;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Tag("postgres") @AutoConfigureMockMvc @Import(AgentMemoryPostgresTest.Keys.class)
@SpringBootTest(properties={"spring.security.oauth2.resourceserver.jwt.issuer-uri=http://issuer.invalid","spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://issuer.invalid/certs"})
class AgentMemoryPostgresTest {
    static org.testcontainers.postgresql.PostgreSQLContainer postgres;
    @DynamicPropertySource static void database(DynamicPropertyRegistry properties){
        postgres=new org.testcontainers.postgresql.PostgreSQLContainer("postgres:17.6-alpine").withDatabaseName("memory_test");postgres.start();
        properties.add("spring.datasource.url",postgres::getJdbcUrl);properties.add("spring.datasource.username",postgres::getUsername);properties.add("spring.datasource.password",postgres::getPassword);
    }
    @AfterAll static void stop(){if(postgres!=null)postgres.stop();}
    @TestConfiguration static class Keys {@Bean @Primary JwtDecoder fixtureDecoder(){return JwtFixture.decoder("ai-orchestrator-service");}}
    @Autowired MockMvc mvc;@Autowired JdbcTemplate jdbc;@Autowired MemoryStore store;@Autowired GraphSessionStore sessions;@Autowired GraphConversationService chat;
    @MockitoBean dev.langchain4j.model.chat.ChatModel model;
    @MockitoBean TrustedIdentityResolver identities;
    @MockitoBean MemoryEmbeddings embeddings;
    Owner alice=new Owner("alice",JwtFixture.customerId("alice")),bob=new Owner("bob",JwtFixture.customerId("bob"));
    Jwt jwt(String who){return JwtFixture.decoder("ai-orchestrator-service").decode(JwtFixture.customer(who));}
    String auth(String who){return "Bearer "+JwtFixture.customer(who);}
    String say(UUID session,String message){return chat.answer(session,jwt("alice"),message,"trace-memory").<String>value("response").orElseThrow();}
    @BeforeEach void data(){
        for(String table:List.of("ai_memory_facts","ai_memory_episodes","ai_memory_profiles","ai_chat_messages","ai_graph_sessions"))jdbc.update("delete from "+table);
        when(identities.customerId(any())).thenAnswer(call->JwtFixture.customerId(((Jwt)call.getArgument(0)).getSubject()));
        when(embeddings.modelId()).thenReturn("fixture");
        when(model.chat(any(dev.langchain4j.model.chat.request.ChatRequest.class))).thenAnswer(c->reply(read(c.getArgument(0))));
        // Two dimensions: money topics and family topics.
        when(embeddings.fact(any())).thenAnswer(c->vector(c.getArgument(0)));when(embeddings.question(any())).thenAnswer(c->vector(c.getArgument(0)));
    }
    static dev.langchain4j.model.chat.response.ChatResponse reply(String text){return dev.langchain4j.model.chat.response.ChatResponse.builder().aiMessage(dev.langchain4j.data.message.AiMessage.from(text)).build();}
    /** Stands in for the model's reading of these fixed messages. */
    static String read(dev.langchain4j.model.chat.request.ChatRequest request){
        String message=((dev.langchain4j.data.message.UserMessage)request.messages().getLast()).singleText();
        String last=message.substring(message.indexOf("Last user message: ")<0?0:message.indexOf("Last user message: ")+19);
        boolean memory=last.startsWith("Remember")||last.startsWith("Do you remember")||last.startsWith("What did we talk");
        if(!message.equals(last))return "{\"intents\":[\""+(memory?"MEMORY":last.contains("balance")?"ACCOUNT":"LOAN")+"\"],\"language\":\"en\"}";
        if(last.startsWith("Remember to"))return "{\"kind\":\"REMINDER\",\"fact\":null}";
        if(last.startsWith("Remember that "))return "{\"kind\":\"SAVE\",\"fact\":\""+last.substring(14)+"\"}";
        return "{\"kind\":\""+(last.startsWith("What did we talk")?"EPISODES":"SEARCH")+"\",\"fact\":null}";
    }
    static Optional<float[]> vector(String text){return Optional.of(text.matches("(?i).*(salary|paid).*")?new float[]{1,0}:text.matches("(?i).*(daughter|school).*")?new float[]{0,1}:new float[]{-1,-1});}
    @Test void savedFactsAreRecalledByMeaningInLaterConversationsAndOnlyForTheirOwner(){
        assertTrue(say(null,"Remember that my salary arrives on the 5th").contains("my salary arrives on the 5th"));say(null,"Remember that my daughter starts university");
        String answer=say(null,"Do you remember when I get paid?");assertTrue(answer.contains("arrives on the 5th"));assertFalse(answer.contains("daughter"));
        assertFalse(say(null,"Do you remember my favourite colour?").contains("salary"));
        assertTrue(store.facts(bob).isEmpty());assertEquals(2,store.facts(alice).size());
    }
    @Test void recallFallsBackToWordsWhenTheEmbeddingModelIsDown(){
        org.mockito.Mockito.doReturn(Optional.empty()).when(embeddings).fact(any());org.mockito.Mockito.doReturn(Optional.empty()).when(embeddings).question(any());
        say(null,"Remember that my salary arrives on the 5th");assertTrue(say(null,"Do you remember my salary day?").contains("5th"));
    }
    @Test void secretsAndRemindersAreNeverStored(){
        for(String secret:List.of("my PIN is 1234","my password is hunter2","my card is 4111 1111 1111 1111","şifrəm 1234","my account is "+UUID.randomUUID()))say(null,"Remember that "+secret);
        assertTrue(say(null,"Remember to pay rent tomorrow").contains("can't set reminders"));
        assertTrue(store.facts(alice).isEmpty());
    }
    @Test void aFactTheCustomerDidNotWriteIsNeverStored(){
        assertThrows(IllegalStateException.class,()->MemoryRequest.interpret((i,m)->"{\"kind\":\"SAVE\",\"fact\":\"I am rich\"}","Remember that I like tea"));
    }
    @Test void episodesListEarlierTopicsButNotTheCurrentConversation(){
        say(null,"Tell me about my loans please");var current=sessions.open(null,"alice",alice.customerId()).id();
        assertTrue(say(current,"What did we talk about last time?").contains("loans"));
        assertEquals(List.of("LOAN"),store.episodes(alice,null,10).getFirst().topics());assertTrue(store.episodes(bob,null,10).isEmpty());
    }
    @Test void disabledMemoryIsNeitherReadNorWritten(){
        say(null,"Remember that my salary arrives on the 5th");store.saveOptions(alice,Options.NONE);
        assertTrue(say(null,"Remember that my daughter starts university").contains("turned off"));assertFalse(say(null,"Do you remember my salary day?").contains("5th"));
        say(null,"Tell me about my loans please");assertTrue(store.episodes(alice,null,10).isEmpty());assertEquals(1,store.facts(alice).size());
    }
    @Test void shortTermMemorySendsOnlyEarlierCustomerMessagesToTheClassifier(){
        var prompts=new ArrayList<String>();
        when(model.chat(any(dev.langchain4j.model.chat.request.ChatRequest.class))).thenAnswer(c->{prompts.add(c.getArgument(0).toString());return reply(read(c.getArgument(0)));});
        var first=chat.answer(null,jwt("alice"),"Tell me about my loans please","trace-one").identity().sessionId();
        say(first,"and which is cheapest for me?");assertTrue(prompts.getLast().contains("- Tell me about my loans please"));
        assertFalse(prompts.getFirst().contains("Earlier user messages:"));assertFalse(prompts.getLast().contains("Loan agent selected"));
        store.saveOptions(alice,new Options(false,true,true,true));say(first,"and which is cheapest for me?");assertFalse(prompts.getLast().contains("Earlier user messages:"));
    }
    @Test void newConversationsStartFromTheRememberedAccountOnlyWhenEnabled(){
        UUID account=UUID.randomUUID();store.savePreferences(alice,account,"az");var existing=sessions.open(null,"alice",alice.customerId()).id();
        assertEquals(account,chat.answer(null,jwt("alice"),"What is my balance?","trace-new").accountContext().accountId());
        assertNull(chat.answer(existing,jwt("alice"),"What is my balance?","trace-old").accountContext().accountId());
        store.saveOptions(alice,new Options(true,false,true,true));
        assertNull(chat.answer(null,jwt("alice"),"What is my balance?","trace-off").accountContext().accountId());
    }
    @Test void longTermPreferenceIsOwnedAndCleared(){
        UUID account=UUID.randomUUID();store.savePreferences(alice,account,"az");
        assertEquals(account,store.preferences(alice).accountId());assertEquals("az",store.preferences(alice).language());assertNull(store.preferences(bob).accountId());
        store.saveOptions(alice,new Options(true,true,false,true));store.clear(alice);
        assertNull(store.preferences(alice).accountId());assertFalse(store.options(alice).semantic());
    }
    @Test void apiEnforcesOwnershipAndCompleteOptions()throws Exception{
        say(null,"Remember that my salary arrives on the 5th");var fact=store.facts(alice).getFirst().id();
        mvc.perform(get("/api/v1/ai/memory")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/ai/memory").header("Authorization","Bearer "+JwtFixture.service("ai-orchestrator-service","ai-orchestrator-service",Set.of()))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/ai/memory").header("Authorization",auth("bob"))).andExpect(status().isOk()).andExpect(jsonPath("$.facts").isEmpty()).andExpect(jsonPath("$.options.semantic").value(true));
        mvc.perform(delete("/api/v1/ai/memory/facts/"+fact).header("Authorization",auth("bob"))).andExpect(status().isNotFound());
        mvc.perform(delete("/api/v1/ai/memory").header("Authorization",auth("bob"))).andExpect(status().isNoContent());assertEquals(1,store.facts(alice).size());
        mvc.perform(put("/api/v1/ai/memory/options").header("Authorization",auth("alice")).contentType("application/json").content("{\"semantic\":false}")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/v1/ai/memory/options").header("Authorization",auth("alice")).contentType("application/json").content("{\"shortTerm\":true,\"longTerm\":true,\"semantic\":false,\"episodic\":true}")).andExpect(status().isOk());assertFalse(store.options(alice).semantic());
        mvc.perform(delete("/api/v1/ai/memory/facts/"+fact).header("Authorization",auth("alice"))).andExpect(status().isNoContent());assertTrue(store.facts(alice).isEmpty());
    }
}
