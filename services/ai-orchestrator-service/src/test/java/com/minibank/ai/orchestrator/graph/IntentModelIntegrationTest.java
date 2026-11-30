package com.minibank.ai.orchestrator.graph;
import com.minibank.ai.orchestrator.ModelConfiguration;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class IntentModelIntegrationTest {
 @Test void qwenAdapterProducesValidatedRoutesAndMalformedOutputFallsBack() throws Exception {
  var output=new AtomicReference<>("{\"intents\":[\"ACCOUNT\",\"LOAN\"]}");var sent=new AtomicReference<String>();
  var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);server.createContext("/api/chat",e->{sent.set(new String(e.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));var json=new tools.jackson.databind.ObjectMapper();byte[] data=json.writeValueAsString(Map.of("model","qwen3:8b","message",Map.of("role","assistant","content",output.get()),"done",true,"done_reason","stop","prompt_eval_count",10,"eval_count",5)).getBytes(StandardCharsets.UTF_8);e.getResponseHeaders().set("Content-Type","application/json");e.sendResponseHeaders(200,data.length);e.getResponseBody().write(data);e.close();});server.start();
  try{var model=new ModelConfiguration().chatModel("http://127.0.0.1:"+server.getAddress().getPort(),0,2048,128,5,false);var router=new IntentRouter(model,1);assertEquals(List.of(Intent.ACCOUNT,Intent.LOAN),router.route("balance and loan"));assertTrue(sent.get().contains("qwen3:8b"));output.set("not structured JSON");assertEquals(List.of(Intent.DEPOSIT),router.route("deposit maturity"));}finally{server.stop(0);}
 }
}
