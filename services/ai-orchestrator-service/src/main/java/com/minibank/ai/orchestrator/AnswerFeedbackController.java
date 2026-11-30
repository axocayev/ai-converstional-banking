package com.minibank.ai.orchestrator;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import com.minibank.foundation.ApiProblem;
import com.minibank.ai.orchestrator.graph.TrustedIdentityResolver;
import com.minibank.security.AccessPolicy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

/** Feedback is an owned review signal; it is never a financial approval or a document mutation. */
@RestController
@RequestMapping("/api/v1/ai")
public class AnswerFeedbackController {
    public enum Reason { NOT_RELEVANT, INCORRECT, INCOMPLETE, OTHER }
    public record Vote(@NotNull Boolean helpful,Reason reason) {}
    private final JdbcTemplate jdbc;private final TrustedIdentityResolver identities;
    public AnswerFeedbackController(JdbcTemplate jdbc,TrustedIdentityResolver identities){this.jdbc=jdbc;this.identities=identities;}
    @PutMapping("/messages/{id}/feedback")
    public Vote vote(@PathVariable UUID id,@RequestBody @Valid Vote vote,@AuthenticationPrincipal Jwt jwt){
        if(!AccessPolicy.permit(jwt,"CUSTOMER","knowledge:read"))throw new ApiProblem(403,"FORBIDDEN","Feedback access denied");
        if(vote.helpful()&&vote.reason()!=null||!vote.helpful()&&vote.reason()==null)throw new ApiProblem(400,"INVALID_FEEDBACK","Negative feedback requires a reason; positive feedback must omit it");
        UUID customer=identities.customerId(jwt);
        if(customer==null)throw new ApiProblem(403,"FORBIDDEN","Customer identity is required");
        // Conditional insert checks ownership and eligibility in the same statement as the write.
        int changed=jdbc.update("""
          INSERT INTO ai_answer_feedback(message_id,helpful,reason)
          SELECT m.id,?,? FROM ai_chat_messages m JOIN ai_graph_sessions s ON s.id=m.session_id
            JOIN ai_answer_verification v ON v.message_id=m.id
          WHERE m.id=? AND m.role='ASSISTANT' AND s.authenticated_subject=? AND s.customer_id=?
          ON CONFLICT(message_id) DO UPDATE SET helpful=EXCLUDED.helpful,reason=EXCLUDED.reason,updated_at=CURRENT_TIMESTAMP
          """,vote.helpful(),vote.reason()==null?null:vote.reason().name(),id,jwt.getSubject(),customer);
        if(changed!=1)throw new ApiProblem(404,"ANSWER_NOT_FOUND","Answer not found");
        return vote;
    }
    public record Summary(String verificationStatus,String verificationCode,int attempts,Boolean helpful,String reason,UUID documentId,Integer documentVersion,String clause,long count) {}
    @GetMapping("/feedback/summary")
    public List<Summary> summary(@AuthenticationPrincipal Jwt jwt){
        if(!AccessPolicy.permit(jwt,"ADMIN","knowledge:manage"))throw new ApiProblem(403,"FORBIDDEN","Feedback review denied");
        return jdbc.query("select v.status,v.code,v.attempts,f.helpful,f.reason,v.document_id,v.document_version,v.clause,count(*) as total from ai_answer_verification v left join ai_answer_feedback f on f.message_id=v.message_id where v.created_at>=? group by v.status,v.code,v.attempts,f.helpful,f.reason,v.document_id,v.document_version,v.clause order by case when f.helpful=false then 0 else 1 end,total desc limit 100",(r,n)->new Summary(r.getString("status"),r.getString("code"),r.getInt("attempts"),(Boolean)r.getObject("helpful"),r.getString("reason"),r.getObject("document_id",UUID.class),(Integer)r.getObject("document_version"),r.getString("clause"),r.getLong("total")),java.sql.Timestamp.from(java.time.Instant.now().minus(30,java.time.temporal.ChronoUnit.DAYS)));
    }
}
