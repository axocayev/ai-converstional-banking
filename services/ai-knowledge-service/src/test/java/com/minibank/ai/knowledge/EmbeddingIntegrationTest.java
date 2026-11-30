package com.minibank.ai.knowledge;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class EmbeddingIntegrationTest {
 @Test void embedsThroughActualOllamaAdapter() throws Exception {
  var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  server.createContext("/api/embed",e->{byte[] body="{\"model\":\"nomic-embed-text\",\"embeddings\":[[0.1,0.2,0.3]],\"prompt_eval_count\":3}".getBytes(StandardCharsets.UTF_8);e.getRequestBody().readAllBytes();e.getResponseHeaders().set("Content-Type","application/json");e.sendResponseHeaders(200,body.length);e.getResponseBody().write(body);e.close();});
  server.createContext("/api/embeddings",e->{byte[] body="{\"embedding\":[0.1,0.2,0.3]}".getBytes(StandardCharsets.UTF_8);e.getRequestBody().readAllBytes();e.getResponseHeaders().set("Content-Type","application/json");e.sendResponseHeaders(200,body.length);e.getResponseBody().write(body);e.close();});server.start();
  try{var model=new EmbeddingConfiguration().embeddingModel("http://127.0.0.1:"+server.getAddress().getPort(),5,"nomic-embed-text");assertEquals(3,model.embed("Public demo guide").content().vector().length);var health=new ModelHealth(model);health.verify();assertEquals("UP",health.health().getStatus().getCode());}finally{server.stop(0);}
 }
}
