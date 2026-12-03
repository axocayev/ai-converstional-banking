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
        var patch = new HashMap<String, Object>();
        List<Intent> intents = state.intents();
        if (intents.isEmpty()) {
            var route = router.route(state.userMessage(), state.conversationSummary(), state.recentMessages(), state.transferContext().awaiting().question());
            intents = route.intents();
            // The account context is saved with the conversation, so a reply without words keeps its language.
            var account = state.accountContext();
            if (!route.language().isEmpty())
                patch.put("accountContext", new AccountAgent.Context(account.accountId(), account.query(), route.language()));
        }
        if (state.cursor() >= intents.size() || state.cursor() >= 3)
            throw new IllegalStateException("Handoff limit reached");
        patch.putAll(Map.of("detectedIntent", intents, "selectedAgent", intents.get(state.cursor()), "cursor", state.cursor() + 1));
        return patch;
    }
}
