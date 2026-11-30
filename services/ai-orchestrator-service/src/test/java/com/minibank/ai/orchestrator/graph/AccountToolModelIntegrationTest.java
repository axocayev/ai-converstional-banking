package com.minibank.ai.orchestrator.graph;
import com.minibank.ai.orchestrator.ModelConfiguration;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
class AccountToolModelIntegrationTest {
 @Test void realOllamaAdapterEmitsToolCallsExecutedByLangChainWithNoCredentialsInPrompt()throws Exception{
  var fixture=new AccountAgentTest();fixture.setup();var json=new ObjectMapper();var calls=new AtomicInteger();
  var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  server.createContext("/api/chat",e->{try{
   String body=new String(e.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);assertFalse(body.contains("fixture"));assertFalse(body.contains("alice"));assertFalse(body.contains("Bearer"));
   var request=json.readTree(body);assertTrue(request.path("tools").isArray());assertEquals(1,request.path("tools").size());
   var instruction=json.readTree(request.path("messages").get(1).path("content").asText());String name=instruction.path("tool").asText();
   byte[] reply=json.writeValueAsBytes(Map.of("model","qwen3:8b","message",Map.of("role","assistant","content","","tool_calls",List.of(Map.of("function",Map.of("name",name,"arguments",instruction.path("arguments"))))),"done",true,"done_reason","stop","prompt_eval_count",10,"eval_count",5));
   calls.incrementAndGet();e.getResponseHeaders().set("Content-Type","application/json");e.sendResponseHeaders(200,reply.length);e.getResponseBody().write(reply);
  }finally{e.close();}});server.start();
  try{
   var model=new ModelConfiguration().chatModel("http://127.0.0.1:"+server.getAddress().getPort(),0,2048,256,5,false);
   var result=new AccountAgent(model).answer("What is my balance?",AccountAgent.Context.empty(),fixture.tools);
   assertEquals("OK",result.answer().status());assertEquals("750.10",result.answer().accounts().getFirst().balance());assertEquals(2,calls.get());
  }finally{server.stop(0);}
 }
}
