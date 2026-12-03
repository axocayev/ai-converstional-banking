package com.minibank.ai.orchestrator.graph;
import java.util.*;
import org.springframework.stereotype.Component;
@Component
public class ResponseNode {
 public Map<String,Object> apply(BankingAgentState state){
  String readResults=state.toolResults().stream().map(r->r.agent().equals("ACCOUNT")&&state.accountAnswer()!=null?state.accountAnswer().displayText():(r.agent().equals("LOAN")||r.agent().startsWith("TRANSFER")||r.agent().equals("KNOWLEDGE")||r.agent().equals("MEMORY"))?r.detail():r.agent()+": "+r.status()+" "+r.detail()).collect(java.util.stream.Collectors.joining("\n"));
  String response=state.error().equals("TOOL_AUTHORIZATION_DENIED")?"Banking tool authorization denied. No alternative prompt can grant access. Reference: "+state.traceId():state.error().isEmpty()?(state.toolResults().stream().noneMatch(r->!r.status().equals("NOT_CONFIGURED"))?String.join("\n\n",state.answers()):readResults):"The request could not be completed. No banking action was performed. Reference: "+state.traceId();
  return Map.of("response",response,"conversationSummary","Previous topics: "+state.intents()+"; outcome: "+(state.error().isEmpty()?(state.transferAction()!=null?"AWAITING_DEDICATED_APPROVAL":"READ_ONLY"):"ERROR"));
 }
}
