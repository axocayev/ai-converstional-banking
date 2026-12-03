package com.minibank.ai.orchestrator.graph;

import java.util.*;

import org.springframework.stereotype.Component;

@Component
public class ToolRetrieverNode {
    private final AccountAgent accountAgent;
    private final Interpreter interpreter;

    public ToolRetrieverNode(AccountAgent agent, Interpreter interpreter) {
        this.accountAgent = agent;
        this.interpreter = interpreter;
    }

    public Map<String, Object> apply(BankingAgentState state, com.minibank.ai.tools.BankingToolsFactory.ReadOnlyTools bound) {
        if (!state.error().isEmpty()) return Map.of();
        if(state.selectedAgent()==Intent.TRANSFER_HISTORY){
            boolean az=state.azerbaijani();
            Integer count=ReadRequest.interpret(interpreter,state.userMessage()).limit();
            int limit=count==null?5:count;
            String detail=az?"Köçürmə sayı 1–20 aralığında bir ədəd olmalıdır.":"Specify one transfer count between 1 and 20.",status="INVALID";
            if(limit>=1&&limit<=20){
                var history=bound.transfers().getRecentTransfers(limit);status=history.status().name();
                detail=TransferHistoryDisplay.format(history,limit,az);
            }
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
            // The customer's next short reply answers this account question, not an older transfer question.
            if (outcome.answer().selectionRequired()) patch.put("transferContext",state.transferContext().waiting(TransferAgent.Awaiting.NONE));
            if (outcome.answer().status().equals("DENIED")) patch.put("error", "TOOL_AUTHORIZATION_DENIED");
            return Map.copyOf(patch);
        }
        var request = state.selectedAgent() == Intent.LOAN || state.selectedAgent() == Intent.DEPOSIT ? ReadRequest.interpret(interpreter, state.userMessage()) : null;
        boolean own = request != null && request.kind() == ReadRequest.Kind.OWN;
        com.minibank.ai.BankingContracts.Result<?> result = switch (state.selectedAgent()) {
            case ACCOUNT -> bound.accounts().accountBalances();
            case LOAN -> own ? bound.loans().getMyLoans(0, 10) : bound.loans().getLoanProducts();
            case DEPOSIT -> own ? bound.deposits().getMyDeposits(0, 10) : bound.deposits().getDepositProducts();
            default -> null;
        };
        if (result == null) return apply(state);
        var results = new ArrayList<>(state.toolResults());
        String detail = state.selectedAgent() == Intent.LOAN ? LoanDisplay.format(result, state.azerbaijani()) : result.status() == com.minibank.ai.BankingContracts.Status.OK ? new tools.jackson.databind.ObjectMapper().writeValueAsString(result.data()) : result.code();
        if (request.kind() == ReadRequest.Kind.APPLY && result.status() == com.minibank.ai.BankingContracts.Status.OK && !((List<?>) result.data()).isEmpty()) detail += "\n\n" + ReadRequest.howToApply(state.selectedAgent(), state.azerbaijani());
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
