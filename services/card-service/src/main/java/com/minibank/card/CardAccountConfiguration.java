package com.minibank.card;

import com.minibank.foundation.InternalClientsConfiguration.InternalTokenProvider;
import com.minibank.foundation.ApiProblem;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.*;
@Configuration @ConditionalOnProperty(name="minibank.identity.remote",havingValue="true")
public class CardAccountConfiguration {
    @Bean CardAccountClient cardAccounts(InternalTokenProvider tokens, @Value("${ACCOUNT_SERVICE_URL:http://localhost:8082}") String url) {
        var factory=new SimpleClientHttpRequestFactory(); factory.setConnectTimeout(Duration.ofSeconds(3)); factory.setReadTimeout(Duration.ofSeconds(5));
        var client=RestClient.builder().baseUrl(url).requestFactory(factory).build();
        return id -> {
            try {
                var value=client.get().uri("/internal/v1/accounts/{id}/card-eligibility",id).headers(h -> {
                    h.setBearerAuth(tokens.token("card-eligibility"));
                    String correlation=org.slf4j.MDC.get("correlationId"); if(correlation!=null) h.set("X-Correlation-ID",correlation);
                }).retrieve().body(CardAccountClient.Eligibility.class);
                if(value==null || !id.equals(value.accountId()) || value.customerId()==null) throw new IllegalStateException("Invalid account response");
                return value;
            } catch(RestClientResponseException e) {
                if(e.getStatusCode().value()==404) throw new ApiProblem(404,"ACCOUNT_NOT_FOUND","Account not found");
                throw new ApiProblem(503,"ACCOUNT_SERVICE_UNAVAILABLE","Account eligibility unavailable");
            } catch(ApiProblem e) { throw e; }
            catch(Exception e) { throw new ApiProblem(503,"ACCOUNT_SERVICE_UNAVAILABLE","Account eligibility unavailable"); }
        };
    }
}
