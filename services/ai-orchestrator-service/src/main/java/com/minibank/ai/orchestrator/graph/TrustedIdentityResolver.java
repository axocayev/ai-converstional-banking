package com.minibank.ai.orchestrator.graph;
import java.util.*;
import com.minibank.foundation.ApiProblem;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
@Component
public class TrustedIdentityResolver {
 private final RestClient http;
 public TrustedIdentityResolver(@Value("${CUSTOMER_SERVICE_URL:http://customer-service:8080}") String base){var factory=new org.springframework.http.client.SimpleClientHttpRequestFactory();factory.setConnectTimeout(java.time.Duration.ofSeconds(3));factory.setReadTimeout(java.time.Duration.ofSeconds(5));http=RestClient.builder().baseUrl(base).requestFactory(factory).build();}
 public UUID customerId(Jwt jwt){
  try{var result=http.get().uri("/api/v1/me").headers(h->h.setBearerAuth(jwt.getTokenValue())).retrieve().body(Map.class);
   if(result==null||!jwt.getSubject().equals(result.get("subject")))throw new IllegalStateException("Identity mismatch");
   Object id=result.get("customerId");return id==null?null:UUID.fromString(id.toString());
  }catch(Exception e){throw new ApiProblem(503,"IDENTITY_UNAVAILABLE","Trusted identity resolution is unavailable");}
 }
}
