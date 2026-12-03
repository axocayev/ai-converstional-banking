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
 @Test void realOllamaAdapterSendsOneRedactedInterpretationRequestWithNoCredentialsOrTools()throws Exception{
  var fixture=new AccountAgentTest();fixture.setup();var json=new ObjectMapper();var calls=new AtomicInteger();
  var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  server.createContext("/api/chat",e->{try{
   String body=new String(e.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);assertFalse(body.contains("fixture"));assertFalse(body.contains("alice"));assertFalse(body.contains("Bearer"));
   assertFalse(body.contains(AccountAgentTest.A.toString()));
   var request=json.readTree(body);assertTrue(request.path("tools").isEmpty());
   assertEquals(0.0,request.path("options").path("temperature").asDouble(-1));assertEquals(2048,request.path("options").path("num_ctx").asInt());assertFalse(request.path("think").asBoolean(true));
   byte[] reply=json.writeValueAsBytes(Map.of("model","qwen3:8b","message",Map.of("role","assistant","content","{\"query\":\"BALANCE\",\"account\":null,\"limit\":null}"),"done",true,"done_reason","stop","prompt_eval_count",10,"eval_count",5));
   calls.incrementAndGet();e.getResponseHeaders().set("Content-Type","application/json");e.sendResponseHeaders(200,reply.length);e.getResponseBody().write(reply);
  }finally{e.close();}});server.start();
  try{
   var model=new ModelConfiguration().chatModel("http://127.0.0.1:"+server.getAddress().getPort(),0.2,2048,256,5,false,"qwen3:8b");
   var result=new AccountAgent(Interpreter.of(model)).answer("How much money is in "+AccountAgentTest.A+"?",AccountAgent.Context.empty(),fixture.tools);
   assertEquals("OK",result.answer().status());assertEquals("750.10",result.answer().accounts().getFirst().balance());assertEquals(1,calls.get());
  }finally{server.stop(0);}
 }
}
