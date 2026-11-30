package com.minibank.loan;

import java.time.Duration;
import java.util.*;
import com.minibank.foundation.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.*;
@Configuration @ConditionalOnProperty(name="minibank.identity.remote",havingValue="true")
public class LoanAccountConfiguration {
 @Bean LoanAccountClient loanAccounts(InternalClientsConfiguration.InternalTokenProvider tokens,@Value("${ACCOUNT_SERVICE_URL:http://localhost:8082}") String url) {
    var factory=new SimpleClientHttpRequestFactory();factory.setConnectTimeout(Duration.ofSeconds(3));factory.setReadTimeout(Duration.ofSeconds(20));
    var client=RestClient.builder().baseUrl(url).requestFactory(factory).build();
    return new LoanAccountClient() {
        private void headers(org.springframework.http.HttpHeaders h,String scope) { h.setBearerAuth(tokens.token(scope));String correlation=org.slf4j.MDC.get("correlationId");if(correlation!=null) h.set("X-Correlation-ID",correlation); }
        public Eligibility eligibility(UUID id) {
            try {
                var result=client.get().uri("/internal/v1/accounts/{id}/loan-eligibility",id).headers(h -> headers(h,"loan-eligibility")).retrieve().body(Eligibility.class);
                if(result==null || !id.equals(result.accountId()) || result.customerId()==null) throw new IllegalStateException("Invalid account response");return result;
            } catch(RestClientResponseException e) {
                if(e.getStatusCode().value()==404) throw new LoanProblem(404,"ACCOUNT_NOT_FOUND","Account not found");
                if(e.getStatusCode().value()==403) {
                    ApiError error=null;try {error=e.getResponseBodyAs(ApiError.class);} catch(RuntimeException malformed) { /* Unknown upstream errors fail closed below. */ }
                    if(error!=null && "CUSTOMER_BLOCKED".equals(error.code())) throw new LoanProblem(403,"CUSTOMER_BLOCKED","Customer is blocked");
                }
                throw new LoanProblem(503,"ACCOUNT_ELIGIBILITY_UNAVAILABLE","Account eligibility is unavailable");
            } catch(LoanProblem e) { throw e; } catch(Exception e) { throw new LoanProblem(503,"ACCOUNT_ELIGIBILITY_UNAVAILABLE","Account eligibility is unavailable"); }
        }
        public Optional<Outcome> outcome(UUID id) {
            try {
                var result=client.get().uri("/internal/v1/account-operations/loan-disbursements/{id}/outcome",id).headers(h -> headers(h,"operation-read")).retrieve().body(Outcome.class);
                if(result==null) throw new IllegalStateException("Empty receipt");return Optional.of(result);
            } catch(RestClientResponseException e) { if(e.getStatusCode().value()==404) return Optional.empty();throw new LoanProblem(503,"DISBURSEMENT_OUTCOME_UNKNOWN","Disbursement outcome is unavailable"); }
        }
        public void post(DisbursementWork w) {
            client.post().uri("/internal/v1/account-operations/loan-disbursements").headers(h -> {headers(h,"loan-posting");h.set("Idempotency-Key",w.postingKey());})
                .body(Map.of("operationId",w.operationId(),"loanId",w.applicationId(),"accountId",w.accountId(),"amount",w.amount().toPlainString(),"currency",w.currency(),"description",w.description())).retrieve().toBodilessEntity();
        }
    };
 }
}
