package com.minibank.ai.orchestrator.graph;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import com.minibank.foundation.ApiProblem;
import static org.junit.jupiter.api.Assertions.*;
class SessionStoreTest {
 JdbcTemplate jdbc;GraphSessionStore store;org.springframework.jdbc.datasource.SingleConnectionDataSource source;
 @BeforeEach void setup() throws Exception {source=new org.springframework.jdbc.datasource.SingleConnectionDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=PostgreSQL;DB_CLOSE_DELAY=-1","sa","",true);jdbc=new JdbcTemplate(source);jdbc.execute("CREATE TABLE ai_graph_sessions(id UUID PRIMARY KEY,authenticated_subject VARCHAR(255) NOT NULL,customer_id UUID,conversation_summary VARCHAR(512) NOT NULL,version BIGINT NOT NULL,selected_account_id UUID,account_query VARCHAR(20) DEFAULT 'BALANCE',account_language VARCHAR(2) DEFAULT 'en',transfer_context TEXT NOT NULL DEFAULT '{}',updated_at TIMESTAMP WITH TIME ZONE NOT NULL)");jdbc.execute("CREATE TABLE ai_chat_messages(id UUID PRIMARY KEY,session_id UUID NOT NULL,role VARCHAR(16) NOT NULL,content TEXT NOT NULL,created_at TIMESTAMP WITH TIME ZONE NOT NULL,sequence BIGINT NOT NULL,UNIQUE(session_id,sequence))");jdbc.execute(new org.springframework.core.io.ClassPathResource("db/changelog/ai-feedback.sql").getContentAsString(java.nio.charset.StandardCharsets.UTF_8));store=new GraphSessionStore(jdbc);}
 @AfterEach void close(){source.destroy();}
 @Test void sessionCannotBeClaimedByAnotherSubjectOrCustomer(){var customer=UUID.randomUUID();var session=store.open(null,"alice",customer);assertEquals(404,assertThrows(ApiProblem.class,()->store.open(session.id(),"bob",customer)).status());assertEquals(404,assertThrows(ApiProblem.class,()->store.open(session.id(),"alice",UUID.randomUUID())).status());assertEquals(404,assertThrows(ApiProblem.class,()->store.open(UUID.randomUUID(),"alice",customer)).status());}
 @Test void persistsSummaryAndPreventsConcurrentLostUpdates(){var session=store.open(null,"alice",UUID.randomUUID());var identity=new BankingAgentState.Identity(session.id(),session.subject(),session.customerId());var result=GraphRoutingTest.graph(m->"{\"intents\":[\"ACCOUNT\"],\"language\":null}").run(identity,"account","","trace-save");store.save(session,result);var next=store.open(session.id(),"alice",session.customerId());assertEquals(1,next.version());assertEquals(result.conversationSummary(),next.summary());var followup=GraphRoutingTest.graph(message->{assertTrue(message.contains("Previous topics: [ACCOUNT]"));return "{\"intents\":[\"ACCOUNT\"],\"language\":null}";}).run(identity,"What about that?",next.summary(),"trace-followup");assertEquals(Intent.ACCOUNT,followup.selectedAgent());assertEquals(409,assertThrows(ApiProblem.class,()->store.save(session,result)).status());}
 @Test void historyPersistsAcrossStoreRestartAndIsIsolated(){UUID customer=UUID.randomUUID();var session=store.open(null,"alice",customer);var identity=new BankingAgentState.Identity(session.id(),"alice",customer);var result=GraphRoutingTest.graph(m->"{\"intents\":[\"ACCOUNT\"],\"language\":null}").run(identity,"balance password=private-value","","trace-history");store.save(session,result);var restarted=new GraphSessionStore(jdbc);assertEquals(2,restarted.messages(session.id(),"alice",customer).size());assertFalse(restarted.messages(session.id(),"alice",customer).getFirst().text().contains("private-value"));assertEquals(1,restarted.list("alice",customer).size());assertTrue(restarted.list("bob",customer).isEmpty());assertEquals(404,assertThrows(ApiProblem.class,()->restarted.messages(session.id(),"bob",customer)).status());assertEquals(409,assertThrows(ApiProblem.class,()->restarted.save(session,result)).status());assertEquals(2,restarted.messages(session.id(),"alice",customer).size());}
 @Test void legacyFourFieldTransferDraftRemainsReadable(){
  UUID customer=UUID.randomUUID(),source=UUID.randomUUID();var session=store.open(null,"alice",customer);
  jdbc.update("update ai_graph_sessions set transfer_context=? where id=?","{\"source\":\""+source+"\",\"recipient\":\"\",\"amount\":\"\",\"reference\":\"\"}",session.id());
  var restored=store.open(session.id(),"alice",customer).transferContext();
  assertEquals(source.toString(),restored.source());assertEquals(TransferAgent.Awaiting.NONE,restored.awaiting());assertEquals("en",restored.language());
 }
 @Test void documentExcerptsNeverPersistInChatHistory(){
  var session=store.open(null,"alice",UUID.randomUUID());var identity=new BankingAgentState.Identity(session.id(),"alice",session.customerId());
  var result=GraphRoutingTest.graph(m->"{\"intents\":[\"KNOWLEDGE\"],\"language\":null}").run(identity,"Explain bank policy","","trace-rag",null,AccountAgent.Context.empty(),TransferAgent.Context.empty(),null,
   state->java.util.Map.of("toolResults",java.util.List.of(new BankingAgentState.ToolResult("KNOWLEDGE","OK","Synthetic secret excerpt"))));
  assertTrue(result.<String>value("response").orElseThrow().contains("Synthetic secret excerpt"));store.save(session,result);
  assertFalse(store.messages(session.id(),"alice",session.customerId()).stream().anyMatch(m->m.text().contains("Synthetic secret excerpt")));
 }
 @Test void storesVerificationWithTheReturnedAssistantMessageAndKeepsEvidenceOutOfHistory(){
  var session=store.open(null,"alice",UUID.randomUUID());var identity=new BankingAgentState.Identity(session.id(),"alice",session.customerId());
  var report=new com.minibank.ai.AnswerVerification("VERIFIED","VERIFIED",2,UUID.randomUUID(),3,2,"2.1.9","a".repeat(64));
  var result=GraphRoutingTest.graph(m->"{\"intents\":[\"KNOWLEDGE\"],\"language\":null}").run(identity,"sprint nədir?","","verify-save",null,AccountAgent.Context.empty(),TransferAgent.Context.empty(),null,
   state->java.util.Map.of("toolResults",java.util.List.of(new BankingAgentState.ToolResult("KNOWLEDGE","OK","Synthetic evidence")),"knowledgeVerification",report));
  var id=store.save(session,result);var messages=store.messages(session.id(),"alice",session.customerId());assertEquals(id,messages.getLast().id());assertEquals(report,messages.getLast().verification());assertFalse(messages.getLast().text().contains("Synthetic evidence"));
  assertEquals(409,assertThrows(ApiProblem.class,()->store.save(session,result)).status());assertEquals(1,jdbc.queryForObject("select count(*) from ai_answer_verification",Integer.class));
 }
}
