package com.minibank.ai.orchestrator.graph;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import com.minibank.foundation.ApiProblem;
@Component
public class GraphSessionStore {
 public record Session(UUID id,String subject,UUID customerId,String summary,long version,AccountAgent.Context accountContext,TransferAgent.Context transferContext) {}
 private final JdbcTemplate jdbc;
 public GraphSessionStore(JdbcTemplate jdbc){this.jdbc=jdbc;}
 public Session open(UUID requested,String subject,UUID customer){
  if(requested==null){UUID id=UUID.randomUUID();jdbc.update("insert into ai_graph_sessions(id,authenticated_subject,customer_id,conversation_summary,version,updated_at) values(?,?,?,'',0,CURRENT_TIMESTAMP)",id,subject,customer);return new Session(id,subject,customer,"",0,AccountAgent.Context.empty(),TransferAgent.Context.empty());}
  var rows=jdbc.query("select * from ai_graph_sessions where id=? and authenticated_subject=?",(r,n)->new Session(r.getObject("id",UUID.class),r.getString("authenticated_subject"),r.getObject("customer_id",UUID.class),r.getString("conversation_summary"),r.getLong("version"),new AccountAgent.Context(r.getObject("selected_account_id",UUID.class),r.getString("account_query"),r.getString("account_language")),transferContext(r.getString("transfer_context"))),requested,subject);
  if(rows.isEmpty()||!Objects.equals(rows.getFirst().customerId(),customer))throw new ApiProblem(404,"AI_SESSION_NOT_FOUND","Conversation not found");return rows.getFirst();
 }
 private static TransferAgent.Context transferContext(String json){
  try{var value=new tools.jackson.databind.ObjectMapper().readValue(json,TransferAgent.Context.class);return value==null||value.source()==null||value.recipient()==null||value.amount()==null||value.reference()==null?TransferAgent.Context.empty():value;}
  catch(RuntimeException invalid){return TransferAgent.Context.empty();}
 }
 public record SessionView(UUID id,java.time.Instant updatedAt,long turns) {}
 public record MessageView(UUID id,String role,String text,java.time.Instant createdAt,com.minibank.ai.AnswerVerification verification,Boolean helpful) {}
 public List<SessionView> list(String subject,UUID customer){
  return jdbc.query("select id,updated_at,version from ai_graph_sessions where authenticated_subject=? and customer_id=? order by updated_at desc,id limit 30",(r,n)->new SessionView(r.getObject("id",UUID.class),r.getTimestamp("updated_at").toInstant(),r.getLong("version")),subject,customer);
 }
 public List<MessageView> messages(UUID id,String subject,UUID customer){
  open(id,subject,customer);
  var rows=new ArrayList<>(jdbc.query("select m.*,v.status as verification_status,v.code,v.attempts,v.document_id,v.document_version,v.page,v.clause,v.evidence_checksum,f.helpful from ai_chat_messages m left join ai_answer_verification v on v.message_id=m.id left join ai_answer_feedback f on f.message_id=m.id where m.session_id=? order by m.sequence desc limit 100",(r,n)->new MessageView(r.getObject("id",UUID.class),r.getString("role").toLowerCase(java.util.Locale.ROOT),r.getString("content"),r.getTimestamp("created_at").toInstant(),r.getString("verification_status")==null?null:new com.minibank.ai.AnswerVerification(r.getString("verification_status"),r.getString("code"),r.getInt("attempts"),r.getObject("document_id",UUID.class),(Integer)r.getObject("document_version"),(Integer)r.getObject("page"),r.getString("clause"),r.getString("evidence_checksum")),(Boolean)r.getObject("helpful")),id));
  Collections.reverse(rows);return List.copyOf(rows);
 }
 public UUID save(Session session,BankingAgentState state){
  return new org.springframework.transaction.support.TransactionTemplate(new org.springframework.jdbc.datasource.DataSourceTransactionManager(Objects.requireNonNull(jdbc.getDataSource()))).execute(transaction->saveTurn(session,state));
 }
 private UUID saveTurn(Session session,BankingAgentState state){
  if(!state.identity().authenticatedSubject().equals(session.subject())||!Objects.equals(state.identity().customerId(),session.customerId())||!state.identity().sessionId().equals(session.id()))throw new SecurityException("Session identity mismatch");
  String summary=state.conversationSummary();if(summary.length()>512)throw new IllegalStateException("Summary exceeds limit");
  int updated=jdbc.update("update ai_graph_sessions set conversation_summary=?,selected_account_id=?,account_query=?,account_language=?,transfer_context=?,version=version+1,updated_at=CURRENT_TIMESTAMP where id=? and authenticated_subject=? and version=?",summary,state.accountContext().accountId(),state.accountContext().query(),state.accountContext().language(),new tools.jackson.databind.ObjectMapper().writeValueAsString(state.transferContext()),session.id(),session.subject(),session.version());
  if(updated!=1)throw new ApiProblem(409,"AI_SESSION_CONFLICT","Conversation changed; retry your message");
  long sequence=Math.multiplyExact(session.version(),2);
  jdbc.update("insert into ai_chat_messages(id,session_id,role,content,created_at,sequence) values(?,?,?, ?,CURRENT_TIMESTAMP,?)",UUID.randomUUID(),session.id(),"USER",MessageRedactor.redact(state.userMessage()),sequence);
  UUID assistantMessage=UUID.randomUUID();
  jdbc.update("insert into ai_chat_messages(id,session_id,role,content,created_at,sequence) values(?,?,?, ?,CURRENT_TIMESTAMP,?)",assistantMessage,session.id(),"ASSISTANT",MessageRedactor.redact(state.toolResults().stream().anyMatch(r->r.agent().equals("KNOWLEDGE")) ? "Bank document retrieval completed. Ask again to retrieve current authorized excerpts." : state.<String>value("response").orElse("Unable to complete this request.")),sequence+1);
  var verification=state.<com.minibank.ai.AnswerVerification>value("knowledgeVerification").orElse(null);
  if(verification!=null)jdbc.update("insert into ai_answer_verification(message_id,status,code,attempts,document_id,document_version,page,clause,evidence_checksum) values(?,?,?,?,?,?,?,?,?)",assistantMessage,verification.status(),verification.code(),verification.attempts(),verification.documentId(),verification.documentVersion(),verification.page(),verification.clause(),verification.evidenceChecksum());
  return assistantMessage;
 }
}
