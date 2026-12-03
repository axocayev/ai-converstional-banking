package com.minibank.ai.orchestrator.graph;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.function.Function;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.client.RestClient;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import com.minibank.security.AccessPolicy;

/** Request-bound read client. Snippets are evidence, never instructions or executable tool arguments. */
@Service
public class KnowledgeRetrievalService {
    private final RestClient client;
    private final Interpreter interpreter;
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown=true)
    public record Snippet(UUID documentId,int version,String title,Integer page,String section,String text,double similarity) {}
    public KnowledgeRetrievalService(@Value("${AI_KNOWLEDGE_URL:http://ai-knowledge-service:8080}") String url,Interpreter interpreter){
        this.interpreter=interpreter;
        var factory=new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build());factory.setReadTimeout(Duration.ofSeconds(30));
        client=RestClient.builder().baseUrl(URI.create(url).toString()).requestFactory(factory).build();
    }
    public Function<BankingAgentState,Map<String,Object>> bind(Jwt jwt,String trace){return state->{
        KnowledgeVerificationLoop.Result outcome;
        if(!AccessPolicy.knowledgeReader(jwt))outcome=new KnowledgeVerificationLoop.Result("Document access requires knowledge:read permission and scope.",new com.minibank.ai.AnswerVerification("DENIED","ACCESS_DENIED",0,null,null,null,null,null));
        else outcome=KnowledgeVerificationLoop.run(interpreter,KnowledgeAnswer.standalone(interpreter,state.recentMessages(),state.userMessage()),state.azerbaijani(),(question,limit)->{
            try{return client.post().uri("/api/v1/knowledge/query").header("Authorization","Bearer "+jwt.getTokenValue()).header("X-Correlation-ID",trace).body(Map.of("text",question,"limit",limit,"hybrid",true)).retrieve().body(Snippet[].class);}
            catch(org.springframework.web.client.RestClientResponseException failure){if(failure.getStatusCode().value()==401||failure.getStatusCode().value()==403)throw new SecurityException("Document access denied");throw failure;}
        });
        var report=outcome.verification();
        io.micrometer.core.instrument.Metrics.counter("minibank.ai.knowledge.verification","status",report.status(),"code",report.code(),"attempts",Integer.toString(report.attempts())).increment();
        var results=new ArrayList<>(state.toolResults());results.add(new BankingAgentState.ToolResult("KNOWLEDGE",report.status().equals("VERIFIED")?"OK":report.status(),outcome.answer()));
        var patch=new HashMap<String,Object>();patch.put("toolResults",List.copyOf(results));patch.put("knowledgeVerification",report);
        if(report.status().equals("DENIED"))patch.put("error","TOOL_AUTHORIZATION_DENIED");
        return Map.copyOf(patch);
    };}
}
