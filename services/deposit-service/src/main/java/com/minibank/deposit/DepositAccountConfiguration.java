package com.minibank.deposit;
import java.time.Duration;
import java.util.*;
import com.minibank.deposit.DepositModels.*;
import com.minibank.foundation.InternalClientsConfiguration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.*;
@Configuration @ConditionalOnProperty(name="minibank.identity.remote",havingValue="true")
public class DepositAccountConfiguration {
 @Bean DepositAccountClient depositAccounts(InternalClientsConfiguration.InternalTokenProvider tokens,@Value("${ACCOUNT_SERVICE_URL:http://localhost:8082}") String url) {
  var factory=new SimpleClientHttpRequestFactory();factory.setConnectTimeout(Duration.ofSeconds(3));factory.setReadTimeout(Duration.ofSeconds(20));
  var client=RestClient.builder().baseUrl(url).requestFactory(factory).build();
  return new DepositAccountClient() {
   private void headers(org.springframework.http.HttpHeaders h,String registration) {h.setBearerAuth(tokens.token(registration));String cid=org.slf4j.MDC.get("correlationId");if(cid!=null)h.set("X-Correlation-ID",cid);}
   public Eligibility eligibility(UUID id) {
    try {var e=client.get().uri("/internal/v1/accounts/{id}/deposit-eligibility",id).headers(h->headers(h,"deposit-eligibility")).retrieve().body(Eligibility.class);
     if(e==null || !id.equals(e.accountId()) || e.customerId()==null || e.availableBalance()==null) throw new IllegalStateException("Malformed account eligibility");return e;
    } catch(RestClientResponseException e) {if(e.getStatusCode().value()==404) throw new DepositProblem(404,"ACCOUNT_NOT_FOUND","Account not found");throw new DepositProblem(503,"ACCOUNT_ELIGIBILITY_UNAVAILABLE","Account eligibility unavailable");}
   }
   public Optional<Outcome> outcome(UUID id) {
    try {var o=client.get().uri("/internal/v1/account-operations/deposit-fundings/{id}/outcome",id).headers(h->headers(h,"operation-read")).retrieve().body(Outcome.class);
     if(o==null) throw new IllegalStateException("Empty funding receipt");return Optional.of(o);
    } catch(RestClientResponseException e) {if(e.getStatusCode().value()==404)return Optional.empty();throw new DepositProblem(503,"FUNDING_OUTCOME_UNKNOWN","Funding outcome unavailable");}
   }
   public void post(Application a,String customerBearer) {
    client.post().uri("/internal/v1/account-operations/deposit-fundings").headers(h->{headers(h,"deposit-posting");h.set("Idempotency-Key","deposit:"+a.id());if(customerBearer!=null)h.set("X-Customer-Authorization",customerBearer);})
     .body(Map.of("operationId",a.operationId(),"depositId",a.id(),"accountId",a.sourceAccountId(),"amount",a.amount().toPlainString(),"currency","AZN","description","Deposit funding "+a.id())).retrieve().toBodilessEntity();
   }
  };
 }
}
