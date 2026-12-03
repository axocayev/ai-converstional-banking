package com.minibank.ai.orchestrator.graph;

import java.util.*;

import org.bsc.langgraph4j.state.AgentState;

/**
 * Identity is supplied by the authenticated request boundary, never by a model/node patch.
 */
public final class BankingAgentState extends AgentState {
    public record Identity(UUID sessionId, String authenticatedSubject, UUID customerId) {
        public Identity {
            Objects.requireNonNull(sessionId);
            if (authenticatedSubject == null || authenticatedSubject.isBlank())
                throw new IllegalArgumentException("Subject required");
        }
    }

    public record ToolResult(String agent, String status, String detail) implements java.io.Serializable {
    }

    public record SourceReference(String id, String title) implements java.io.Serializable {
    }

    private final Identity identity;

    public BankingAgentState(Map<String, Object> data, Identity identity) {
        super(data);
        this.identity = identity;
        if (!identity.sessionId().toString().equals(data.get("sessionId")) || !identity.authenticatedSubject().equals(data.get("authenticatedSubject")) || !Objects.equals(identity.customerId() == null ? "" : identity.customerId().toString(), data.get("customerId")))
            throw new SecurityException("Authenticated state cannot be replaced");
    }

    public Identity identity() {
        return identity;
    }

    @Override
    public String toString() {
        return "BankingAgentState{traceId=" + traceId() + ", agent=" + selectedAgent() + ", steps=" + steps() + "}";
    }

    public TransferAgent.Context transferContext() {
        return this.<TransferAgent.Context>value("transferContext").orElse(TransferAgent.Context.empty());
    }

    public com.minibank.ai.TransferAction transferAction() {
        return this.<com.minibank.ai.TransferAction>value("transferAction").orElse(null);
    }

    public AccountAgent.Context accountContext() {
        return this.<AccountAgent.Context>value("accountContext").orElse(AccountAgent.Context.empty());
    }

    /** Language of the conversation, as read by the router. */
    public String language() {
        return "az".equals(accountContext().language()) ? "az" : "en";
    }

    public boolean azerbaijani() {
        return language().equals("az");
    }

    public com.minibank.ai.AccountAnswer accountAnswer() {
        return this.<com.minibank.ai.AccountAnswer>value("accountAnswer").orElse(null);
    }

    public String userMessage() {
        return this.<String>value("userMessage").orElse("");
    }

    public String conversationSummary() {
        return this.<String>value("conversationSummary").orElse("");
    }

    /** Earlier customer messages from this conversation; untrusted context for classification only. */
    public String recentMessages() {
        return this.<String>value("recentMessages").orElse("");
    }

    public String traceId() {
        return this.<String>value("traceId").orElseThrow();
    }

    public int cursor() {
        return this.<Integer>value("cursor").orElse(0);
    }

    public int steps() {
        return this.<Integer>value("steps").orElse(0);
    }

    public List<Intent> intents() {
        return this.<List<Intent>>value("detectedIntent").orElse(List.of());
    }

    public Intent selectedAgent() {
        return this.<Intent>value("selectedAgent").orElse(Intent.UNSUPPORTED);
    }

    public String error() {
        return this.<String>value("error").orElse("");
    }

    public List<String> answers() {
        return this.<List<String>>value("answers").orElse(List.of());
    }

    public List<ToolResult> toolResults() {
        return this.<List<ToolResult>>value("toolResults").orElse(List.of());
    }

    public List<SourceReference> sourceReferences() {
        return this.<List<SourceReference>>value("sourceReferences").orElse(List.of());
    }

    public static Map<String, Object> initial(Identity id, String message, String summary, String trace) {
        Map<String, Object> state = new HashMap<>();
        state.put("sessionId", id.sessionId().toString());
        state.put("authenticatedSubject", id.authenticatedSubject());
        state.put("customerId", id.customerId() == null ? "" : id.customerId().toString());
        state.put("userMessage", message);
        state.put("conversationSummary", summary);
        state.put("traceId", trace);
        state.put("detectedIntent", List.of());
        state.put("selectedAgent", Intent.UNSUPPORTED);
        state.put("toolResults", List.of());
        state.put("sourceReferences", List.of());
        state.put("pendingActionId", "");
        state.put("approvalState", "NOT_REQUIRED");
        state.put("error", "");
        state.put("response", "");
        state.put("answers", List.of());
        state.put("cursor", 0);
        state.put("steps", 0);
        return Map.copyOf(state);
    }
}
