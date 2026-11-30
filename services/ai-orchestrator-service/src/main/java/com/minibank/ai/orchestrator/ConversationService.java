package com.minibank.ai.orchestrator;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import com.minibank.ai.*;
import com.minibank.foundation.ApiProblem;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.service.*;
import dev.langchain4j.agent.tool.Tool;
import org.bsc.langgraph4j.*;
import org.bsc.langgraph4j.state.AgentState;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import static org.bsc.langgraph4j.action.AsyncNodeAction.node_async;
@Service
public class ConversationService {
 interface Assistant { @SystemMessage("You are MiniBank's demo assistant. Never request passwords or tokens. You cannot execute financial operations. Use demoCurrency when asked for the supported currency.") String answer(@UserMessage String message); }
 public static class ProbeTools {
  final AtomicInteger calls=new AtomicInteger();
  @Tool("Get the supported demo currency") public String demoCurrency(){calls.incrementAndGet();return "AZN";}
 }
 private final Assistant assistant;private final ChatModel model;private final Semaphore permits;
 public ConversationService(ChatModel model,@Value("${AI_MAX_CONCURRENCY:2}") int concurrency){
  if(concurrency<1||concurrency>32)throw new IllegalArgumentException("Concurrency must be 1–32");
  this.model=model;this.permits=new Semaphore(concurrency,true);
  assistant=AiServices.builder(Assistant.class).chatModel(model).tools(new FoundationTools()).build();
 }
 public String answer(String message){return limited(()->{
  var graph=new StateGraph<AgentState>(AgentState::new)
   .addNode("chat",node_async(state->Map.of("answer",assistant.answer(state.<String>value("message").orElseThrow()))))
   .addEdge(StateGraph.START,"chat").addEdge("chat",StateGraph.END).compile();
  return graph.invoke(Map.of("message",message)).orElseThrow().<String>value("answer").orElseThrow();
 });}
 public void verifyTools(){limited(()->{var tools=new ProbeTools();var probe=AiServices.builder(Assistant.class).chatModel(model).tools(tools).build();probe.answer("Call demoCurrency now to obtain the supported currency. Do not guess.");if(tools.calls.get()==0)throw new IllegalStateException("Tool calling probe failed");return true;});}
 public <T> T execute(Callable<T> task){return limited(task);}
 private <T> T limited(Callable<T> task){
  if(!permits.tryAcquire())throw new ApiProblem(429,"AI_BUSY","AI capacity is busy; retry later");
  try{return task.call();}catch(ApiProblem e){throw e;}catch(Exception e){var problem=new ApiProblem(503,"MODEL_UNAVAILABLE","Model request failed; retry later");problem.initCause(e);throw problem;}finally{permits.release();}
 }
}
