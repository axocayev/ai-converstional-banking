package com.minibank.ai.orchestrator.graph;

import java.util.UUID;

import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import com.minibank.ai.orchestrator.ConversationService;
import com.minibank.ai.orchestrator.memory.*;

@Service
public class GraphConversationService {
    private final org.springframework.beans.factory.ObjectProvider<com.minibank.ai.orchestrator.transfer.TransferPreparationService> transfers;
    private final KnowledgeRetrievalService knowledge;
    private final AgentMemory memory;
    private final GraphFactory graphs;
    private final GraphSessionStore sessions;
    private final TrustedIdentityResolver identities;
    private final ConversationService capacity;
    private final org.springframework.beans.factory.ObjectProvider<com.minibank.ai.tools.BankingToolsFactory> tools;

    public GraphConversationService(GraphFactory graphs, GraphSessionStore sessions, TrustedIdentityResolver identities, ConversationService capacity, org.springframework.beans.factory.ObjectProvider<com.minibank.ai.tools.BankingToolsFactory> tools, org.springframework.beans.factory.ObjectProvider<com.minibank.ai.orchestrator.transfer.TransferPreparationService> transfers, KnowledgeRetrievalService knowledge, AgentMemory memory) {
        this.memory=memory;
        this.knowledge=knowledge;
        this.transfers = transfers;
        this.graphs = graphs;
        this.sessions = sessions;
        this.identities = identities;
        this.capacity = capacity;
        this.tools = tools;
    }

    public BankingAgentState answer(UUID requested, Jwt jwt, String message, String trace) {
        return capacity.execute(() -> {
            com.minibank.ai.tools.BankingToolsFactory.ReadOnlyTools bound = null;
            UUID customer;
            var factory = tools.getIfAvailable();
            if (factory != null && com.minibank.security.AccessPolicy.customer(jwt)) {
                try {
                    var context = factory.resolve(jwt, trace);
                    customer = context.customerId();
                    bound = factory.reads(context);
                } catch (com.minibank.ai.tools.ToolDenied denied) {
                    throw new com.minibank.foundation.ApiProblem(403, denied.code(), "Banking tool authorization denied");
                } catch (com.minibank.ai.tools.BankingCallException denied) {
                    throw new com.minibank.foundation.ApiProblem(denied.status() == com.minibank.ai.BankingContracts.Status.DENIED ? 403 : 503, denied.code(), "Banking context is unavailable or denied");
                }
            } else customer = identities.customerId(jwt);
            var session = sessions.open(requested, jwt.getSubject(), customer);
            var identity = new BankingAgentState.Identity(session.id(), jwt.getSubject(), customer);
            var preparation=transfers.getIfAvailable();
            var owner=customer==null?null:new MemoryStore.Owner(jwt.getSubject(),customer);
            var options=memory.options(owner);
            var accountContext=requested==null&&options.longTerm()?memory.preferences(owner):session.accountContext();
            var recent=requested!=null&&options.shortTerm()?memory.recent(session.id()):"";
            var result = graphs.run(identity, message, session.summary(), trace, bound, accountContext, session.transferContext(), preparation==null?null:preparation.bind(jwt,trace),knowledge.bind(jwt,trace),owner==null?null:memory.bind(owner,options),recent);
            result=finalizeVerification(result);
            UUID messageId=sessions.save(session, result);
            // The turn is already saved; losing a memory update must not turn a good answer into an error.
            try{memory.record(owner,result);}
            catch(RuntimeException failure){org.slf4j.LoggerFactory.getLogger(GraphConversationService.class).atWarn().addKeyValue("traceId",trace).addKeyValue("failure",failure.getClass().getSimpleName()).log("AI memory update failed");}
            var saved=new java.util.HashMap<String,Object>(result.data());saved.put("assistantMessageId",messageId);
            return new BankingAgentState(saved,identity);
        });
    }
    static BankingAgentState finalizeVerification(BankingAgentState result){
        var report=result.<com.minibank.ai.AnswerVerification>value("knowledgeVerification").orElse(null);
        if(report==null||!report.status().equals("VERIFIED")||result.error().isEmpty())return result;
        var data=new java.util.HashMap<String,Object>(result.data());
        data.put("knowledgeVerification",new com.minibank.ai.AnswerVerification(result.error().equals("TOOL_AUTHORIZATION_DENIED")?"DENIED":"UNAVAILABLE","GRAPH_FAILED",report.attempts(),null,null,null,null,null));
        return new BankingAgentState(data,result.identity());
    }
}
