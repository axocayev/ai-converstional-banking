package com.minibank.ai.orchestrator.graph;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import com.minibank.foundation.ApiProblem;
import static org.junit.jupiter.api.Assertions.*;
class TrustedIdentityResolverTest {
 @Test void acceptsOnlySubjectMatchedCanonicalIdentity() throws Exception {
  UUID customer=UUID.randomUUID();var response=new java.util.concurrent.atomic.AtomicReference<>("{\"subject\":\"alice\",\"customerId\":\""+customer+"\"}");var header=new java.util.concurrent.atomic.AtomicReference<String>();
  var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);server.createContext("/api/v1/me",e->{header.set(e.getRequestHeaders().getFirst("Authorization"));byte[] data=response.get().getBytes(StandardCharsets.UTF_8);e.getResponseHeaders().set("Content-Type","application/json");e.sendResponseHeaders(200,data.length);e.getResponseBody().write(data);e.close();});server.start();
  try{var resolver=new TrustedIdentityResolver("http://127.0.0.1:"+server.getAddress().getPort());var jwt=Jwt.withTokenValue("test-only-token").header("alg","none").subject("alice").build();assertEquals(customer,resolver.customerId(jwt));assertEquals("Bearer test-only-token",header.get());response.set("{\"subject\":\"attacker\",\"customerId\":\""+customer+"\"}");assertEquals(503,assertThrows(ApiProblem.class,()->resolver.customerId(jwt)).status());}finally{server.stop(0);}
 }
}
