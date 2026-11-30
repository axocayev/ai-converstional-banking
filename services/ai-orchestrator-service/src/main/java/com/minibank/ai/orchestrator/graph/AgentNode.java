package com.minibank.ai.orchestrator.graph;

import java.util.*;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class AgentNode {
    private final Map<Intent, SpecialistAgent> agents = new EnumMap<>(Intent.class);
    private final int attempts;

    public AgentNode(List<SpecialistAgent> specialists,
                     @Value("${AI_AGENT_ATTEMPTS:1}") int attempts) {
        if (attempts < 1 || attempts > 2)
            throw new IllegalArgumentException("Agent attempts must be 1–2");

        this.attempts = attempts;
        for (var agent : specialists)
            if (agents.put(agent.intent(), agent) != null)
                throw new IllegalArgumentException("Duplicate agent");
        if (agents.size() != Intent.values().length)
            throw new IllegalArgumentException("Every intent needs an agent");
    }

    public Map<String, Object> apply(BankingAgentState state) {
        RuntimeException failure = null;
        for (int i = 0; i < attempts; i++)
            try {
                String answer = agents.get(state.selectedAgent()).respond(state);
                if (answer == null || answer.length() > 2000) throw new IllegalStateException("Invalid agent response");
                var answers = new ArrayList<>(state.answers());
                answers.add(answer);
                return Map.of("answers", List.copyOf(answers));
            } catch (RuntimeException e) {
                failure = e;
            }
        throw new IllegalStateException("Agent failed after bounded attempts", failure);
    }
}
