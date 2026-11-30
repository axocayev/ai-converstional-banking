package com.minibank.ai.orchestrator;

import java.util.Map;

import com.minibank.ai.tools.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;

@Configuration
@ConditionalOnProperty(name = "AI_BANKING_TOOLS_ENABLED", havingValue = "true")
public class BankingToolsConfiguration {
    @Bean
    com.minibank.ai.tools.BankingApiClient bankingApiClient(@Value("${AI_TOOLS_CLIENT_SECRET}") String secret,
                                     @Value("${OAUTH_TOKEN_URI:http://keycloak:8080/realms/minibank/protocol/openid-connect/token}") String tokenUri,
                                     @Value("${CUSTOMER_SERVICE_URL:http://customer-service:8080}") String customer,
                                     @Value("${ACCOUNT_SERVICE_URL:http://account-service:8080}") String account,
                                     @Value("${TRANSFER_SERVICE_URL:http://transfer-service:8080}") String transfer,
                                     @Value("${LOAN_SERVICE_URL:http://loan-service:8080}") String loan,
                                     @Value("${DEPOSIT_SERVICE_URL:http://deposit-service:8080}") String deposit,
                                     @Value("${AI_BANK_HTTP_CONNECT_SECONDS:3}") int connect,
                                     @Value("${AI_BANK_HTTP_READ_SECONDS:8}") int read,
                                     @Value("${AI_BANK_MUTATIONS_ENABLED:false}") boolean mutations) {
        if (mutations)
            throw new IllegalStateException("Generic AI mutations are disabled; transfers require the dedicated authenticated approval endpoint");

        var tokens = new ServiceTokens("ai-orchestrator-service", secret, tokenUri);
        var client = new RestBankingApiClient(Map.of("customer-service", customer,
            "account-service", account,
            "transfer-service", transfer,
            "loan-service", loan,
            "deposit-service", deposit),
            tokens::token,
            connect,
            read);
        return client;
    }
    @Bean
    BankingToolsFactory bankingTools(com.minibank.ai.tools.BankingApiClient client) {
        // Generic model/server mutation tools remain disabled. AI-07 has its own secured executor.
        return new BankingToolsFactory(client,new ToolAuthorizationPolicy(false));
    }
}
