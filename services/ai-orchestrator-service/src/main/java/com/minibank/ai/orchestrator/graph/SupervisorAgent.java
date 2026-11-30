package com.minibank.ai.orchestrator.graph;

import java.util.*;

import org.springframework.stereotype.Component;

@Component
public class SupervisorAgent {
    private final IntentRouter router;

    public SupervisorAgent(IntentRouter router) {
        this.router = router;
    }

    public Map<String, Object> apply(BankingAgentState state) {
        boolean transferReply=state.conversationSummary().contains("TRANSFER")&&TransferAgent.interactiveReply(state.userMessage(),state.transferContext());
        List<Intent> intents=state.intents();
        if(intents.isEmpty())intents=transferReply?List.of(Intent.TRANSFER):router.route(state.userMessage(),state.conversationSummary());
        if (state.cursor() >= intents.size() || state.cursor() >= 3)
            throw new IllegalStateException("Handoff limit reached");
        return Map.of("detectedIntent", intents, "selectedAgent", intents.get(state.cursor()), "cursor", state.cursor() + 1);
    }
}
