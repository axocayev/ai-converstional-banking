package com.minibank.transfer;

import java.time.Duration;
import java.util.Optional;
import java.util.Map;
import com.minibank.foundation.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.*;
@Configuration @ConditionalOnProperty(name="minibank.identity.remote",havingValue="true")
public class AccountPostingConfiguration {
    @Bean AccountPostingClient accountPostingClient(InternalClientsConfiguration.InternalTokenProvider tokens,
            @Value("${ACCOUNT_SERVICE_URL:http://localhost:8082}") String url) {
        var factory=new SimpleClientHttpRequestFactory();factory.setConnectTimeout(Duration.ofSeconds(3));factory.setReadTimeout(Duration.ofSeconds(20));
        var client=RestClient.builder().baseUrl(url).requestFactory(factory).build();
        return new AccountPostingClient() {
            private void headers(org.springframework.http.HttpHeaders headers,String registration) {
                headers.setBearerAuth(tokens.token(registration));String correlation=org.slf4j.MDC.get("correlationId");
                if(correlation!=null) headers.set("X-Correlation-ID",correlation);
            }
            @Override public Optional<Outcome> outcome(java.util.UUID operationId) {
                try {
                    var result=client.get().uri("/internal/v1/account-operations/transfers/{id}/outcome",operationId)
                            .headers(h -> headers(h,"operation-read")).retrieve().body(Outcome.class);
                    if(result==null) throw new TransferProblem(503,"POSTING_OUTCOME_UNKNOWN","Empty posting receipt");
                    return Optional.of(result);
                } catch(RestClientResponseException e) {
                    if(e.getStatusCode().value()==404) return Optional.empty();
                    throw new TransferProblem(503,"POSTING_OUTCOME_UNKNOWN","Account posting outcome is unavailable");
                }
            }
            @Override public void post(TransferWork work,String customerAccessToken) {
                client.post().uri("/internal/v1/account-operations/transfers").headers(h -> {
                    headers(h,"transfer-posting");h.set("Idempotency-Key",work.postingKey());
                    if(customerAccessToken!=null) h.set("X-Customer-Authorization","Bearer "+customerAccessToken);
                }).body(body(work)).retrieve().toBodilessEntity();
            }
            @Override public void expire(TransferWork work) {
                client.post().uri("/internal/v1/account-operations/transfers/expire").headers(h -> {
                    headers(h,"transfer-posting");h.set("Idempotency-Key",work.postingKey());
                }).body(body(work)).retrieve().toBodilessEntity();
            }
            private Map<String,Object> body(TransferWork work) {
                return Map.of("operationId",work.operationId(),"transferId",work.id(),"sourceAccountId",work.sourceAccountId(),
                        "destinationAccountId",work.destinationAccountId(),"amount",work.amount().toPlainString(),"currency",work.currency(),"description",work.description());
            }
        };
    }
}
