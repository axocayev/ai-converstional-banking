package com.minibank.ai.orchestrator;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
/** Real LangChain4j HTTP adapter and LangGraph4j execution, deterministic local Ollama protocol fixture. */
class OllamaIntegrationTest {
 @Test void executesToolRoundTripWithThinkingDisabled() throws Exception {
  var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);var requests=new AtomicInteger();
  server.createContext("/api/chat",exchange->{
   String body=new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
   var json=new tools.jackson.databind.ObjectMapper().readTree(body);
   if(!"qwen3:8b".equals(json.path("model").asText()) || json.path("think").asBoolean(true)) {exchange.sendResponseHeaders(400,-1);exchange.close();return;}
   boolean toolResult=false;for(var message:json.path("messages"))if("tool".equals(message.path("role").asText()))toolResult=true;
   String message=toolResult?"{\"role\":\"assistant\",\"content\":\"AZN\"}":"{\"role\":\"assistant\",\"content\":\"\",\"tool_calls\":[{\"function\":{\"name\":\"demoCurrency\",\"arguments\":{}}}]}";
   byte[] response=("{\"model\":\"qwen3:8b\",\"created_at\":\"2026-01-01T00:00:00Z\",\"message\":"+message+",\"done\":true,\"done_reason\":\"stop\",\"prompt_eval_count\":10,\"eval_count\":2}").getBytes(StandardCharsets.UTF_8);
   requests.incrementAndGet();exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(200,response.length);exchange.getResponseBody().write(response);exchange.close();
  });server.start();
  try{
   var model=new ModelConfiguration().chatModel("http://127.0.0.1:"+server.getAddress().getPort(),0.0,2048,128,5,false,"qwen3:8b");
   var service=new ConversationService(model,1);service.verifyTools();assertEquals("AZN",service.answer("Use demoCurrency"));assertEquals(4,requests.get());
  }finally{server.stop(0);}
 }
 @Test void rejectsInvalidModelLimits(){assertThrows(IllegalArgumentException.class,()->new ModelConfiguration().chatModel("http://localhost",0,512,1024,1,false,"qwen3:8b"));}
 @Test void busyCapacityKeepsTheLastProbeResult(){
  var service=org.mockito.Mockito.mock(ConversationService.class);var health=new ModelHealth(service);
  var busy=new com.minibank.foundation.ApiProblem(429,"AI_BUSY","Busy");
  org.mockito.Mockito.doThrow(busy).doNothing().doThrow(busy).doThrow(new com.minibank.foundation.ApiProblem(503,"MODEL_UNAVAILABLE","Down")).when(service).verifyTools();
  for(String expected:new String[]{"DOWN","UP","UP","DOWN"}){health.verify();assertEquals(expected,health.health().getStatus().getCode());}
 }
 @Test void healthStaysDownWhenProbeFails(){var service=org.mockito.Mockito.mock(ConversationService.class);org.mockito.Mockito.doThrow(new RuntimeException()).when(service).verifyTools();var health=new ModelHealth(service);health.verify();assertEquals("DOWN",health.health().getStatus().getCode());}
}
