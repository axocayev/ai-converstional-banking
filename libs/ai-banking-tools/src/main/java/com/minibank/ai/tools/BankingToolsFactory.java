package com.minibank.ai.tools;

import java.util.*;

import dev.langchain4j.agent.tool.Tool;
import org.springframework.security.oauth2.jwt.Jwt;

public final class BankingToolsFactory {
    public record ReadOnlyTools(AccountTools accounts,
                                TransferTools transfers,
                                LoanTools loans,
                                DepositTools deposits) {
        public List<Object> asWhitelist() {
            List<Object> tools = List.of(accounts, transfers, loans, deposits);
            Set<String> names = new HashSet<>();
            for (var object : tools)
                for (var method : object.getClass().getMethods())
                    if (method.isAnnotationPresent(Tool.class)) {
                        if (!ToolAuthorizationPolicy.READ_ONLY_TOOL_METHODS.contains(method.getName()) || !names.add(method.getName()))
                            throw new SecurityException("Unexpected model tool");
                    }
            if (!names.equals(ToolAuthorizationPolicy.READ_ONLY_TOOL_METHODS))
                throw new SecurityException("Tool whitelist incomplete");
            return tools;
        }
    }

    private final BankingApiClient client;
    private final CustomerContextResolver resolver;
    private final ToolAuthorizationPolicy policy;

    public BankingToolsFactory(BankingApiClient client, ToolAuthorizationPolicy policy) {
        this.client = client;
        this.resolver = new CustomerContextResolver(client);
        this.policy = policy;
    }

    public CustomerContext resolve(Jwt user, String correlation) {
        return resolver.resolve(user, correlation);
    }

    public ReadOnlyTools reads(CustomerContext context) {
        var result = new ReadOnlyTools(new AccountTools(context, client, policy), new TransferTools(context, client, policy), new LoanTools(context, client, policy), new DepositTools(context, client, policy));
        result.asWhitelist();
        return result;
    }

    public FinancialOperationTools serverOperations(CustomerContext context) {
        return new FinancialOperationTools(context, client, policy);
    }
}
