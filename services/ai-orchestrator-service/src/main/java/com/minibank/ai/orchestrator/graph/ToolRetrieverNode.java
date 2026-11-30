package com.minibank.ai.orchestrator.graph;

import java.util.*;

import org.springframework.stereotype.Component;

@Component
public class ToolRetrieverNode {
    private final AccountAgent accountAgent;

    public ToolRetrieverNode() {
        this.accountAgent = new AccountAgent();
    }

    @org.springframework.beans.factory.annotation.Autowired
    public ToolRetrieverNode(AccountAgent agent) {
        this.accountAgent = agent;
    }

    public Map<String, Object> apply(BankingAgentState state, com.minibank.ai.tools.BankingToolsFactory.ReadOnlyTools bound) {
        if (!state.error().isEmpty()) return Map.of();
        if(state.selectedAgent()==Intent.TRANSFER&&TransferHistoryQuery.requested(state.userMessage())){
            boolean az=TransferHistoryQuery.azerbaijani(state.userMessage());
            com.minibank.ai.BankingContracts.Result<List<com.minibank.ai.BankingContracts.TransferHistoryItem>> history;
            String detail;String status;
            try{
                int limit=TransferHistoryQuery.limit(state.userMessage());
                history=bound.transfers().getRecentTransfers(limit);status=history.status().name();
                detail=TransferHistoryDisplay.format(history,limit,az);
            }catch(IllegalArgumentException invalid){status="INVALID";detail=az?"Köçürmə sayı 1–20 aralığında bir ədəd olmalıdır.":"Specify one transfer count between 1 and 20.";}
            var results=new ArrayList<>(state.toolResults());results.add(new BankingAgentState.ToolResult("TRANSFER",status,detail));
            var patch=new HashMap<String,Object>();patch.put("toolResults",List.copyOf(results));
            // A history response is not a request for a draft amount; pause any pending question.
            patch.put("transferContext",state.transferContext().waiting(TransferAgent.Awaiting.NONE));
            if(status.equals("DENIED"))patch.put("error","TOOL_AUTHORIZATION_DENIED");return Map.copyOf(patch);
        }
        if (state.selectedAgent() == Intent.ACCOUNT) {
            var outcome = accountAgent.answer(state.userMessage(), state.accountContext(), bound.accounts());
            var results = new ArrayList<>(state.toolResults());
            results.add(new BankingAgentState.ToolResult("ACCOUNT", outcome.answer().status(), outcome.answer().displayText()));
            var patch = new HashMap<String, Object>();
            patch.put("toolResults", List.copyOf(results));
            patch.put("accountAnswer", outcome.answer());
            patch.put("accountContext", outcome.context());
            if(AccountHistoryQuery.requested(state.userMessage()))patch.put("transferContext",state.transferContext().waiting(TransferAgent.Awaiting.NONE));
            if (outcome.answer().status().equals("DENIED")) patch.put("error", "TOOL_AUTHORIZATION_DENIED");
            return Map.copyOf(patch);
        }
        com.minibank.ai.BankingContracts.Result<?> result = switch (state.selectedAgent()) {
            case ACCOUNT -> bound.accounts().accountBalances();
            case LOAN ->
                state.userMessage().toLowerCase(java.util.Locale.ROOT).matches("(?s).*(product|catalog|available|məhsul|mehsul).*") ? bound.loans().getLoanProducts() : bound.loans().getMyLoans(0, 10);
            case DEPOSIT ->
                state.userMessage().toLowerCase(java.util.Locale.ROOT).matches("(?s).*(product|catalog|available|məhsul|mehsul).*") ? bound.deposits().getDepositProducts() : bound.deposits().getMyDeposits(0, 10);
            default -> null;
        };
        if (result == null) return apply(state);
        var results = new ArrayList<>(state.toolResults());
        String detail = state.selectedAgent() == Intent.LOAN ? LoanDisplay.format(result, state.userMessage()) : result.status() == com.minibank.ai.BankingContracts.Status.OK ? new tools.jackson.databind.ObjectMapper().writeValueAsString(result.data()) : result.code();
        results.add(new BankingAgentState.ToolResult(state.selectedAgent().name(), result.status().name(), detail));
        if (result.status() == com.minibank.ai.BankingContracts.Status.DENIED)
            return Map.of("toolResults", List.copyOf(results), "error", "TOOL_AUTHORIZATION_DENIED");
        return Map.of("toolResults", List.copyOf(results));
    }

    public Map<String, Object> apply(BankingAgentState state) {
        if (!state.error().isEmpty()) return Map.of();
        var results = new ArrayList<>(state.toolResults());
        results.add(new BankingAgentState.ToolResult(state.selectedAgent().name(), "NOT_CONFIGURED", "No banking or retrieval operation was executed"));
        return Map.of("toolResults", List.copyOf(results), "sourceReferences", List.of());
    }
}
