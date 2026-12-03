package com.minibank.ai.orchestrator.graph;

import java.util.*;
import java.util.function.Function;

import org.bsc.langgraph4j.*;
import org.springframework.stereotype.Component;

import static org.bsc.langgraph4j.action.AsyncNodeAction.node_async;
import static org.bsc.langgraph4j.action.AsyncEdgeAction.edge_async;

@Component
public class GraphFactory {
    private static final Set<String> PROTECTED = Set.of("sessionId", "authenticatedSubject", "customerId", "userMessage", "recentMessages", "traceId", "pendingActionId", "approvalState");
    private final SupervisorAgent supervisor;
    private final AgentNode agents;
    private final ToolRetrieverNode tools;
    private final ResponseNode response;

    public GraphFactory(SupervisorAgent supervisor, AgentNode agents, ToolRetrieverNode tools, ResponseNode response) {
        this.supervisor = supervisor;
        this.agents = agents;
        this.tools = tools;
        this.response = response;
    }

    public BankingAgentState run(BankingAgentState.Identity identity, String message, String summary, String trace) {
        return run(identity, message, summary, trace, null);
    }

    public BankingAgentState run(BankingAgentState.Identity identity, String message, String summary, String trace, com.minibank.ai.tools.BankingToolsFactory.ReadOnlyTools boundTools) {
        return run(identity, message, summary, trace, boundTools, AccountAgent.Context.empty());
    }

    public BankingAgentState run(BankingAgentState.Identity identity, String message, String summary, String trace, com.minibank.ai.tools.BankingToolsFactory.ReadOnlyTools boundTools, AccountAgent.Context accountContext) {
        return run(identity, message, summary, trace, boundTools, accountContext, TransferAgent.Context.empty(), null);
    }

    public BankingAgentState run(BankingAgentState.Identity identity, String message, String summary, String trace, com.minibank.ai.tools.BankingToolsFactory.ReadOnlyTools boundTools, AccountAgent.Context accountContext, TransferAgent.Context transferContext, Function<BankingAgentState, Map<String, Object>> transferPreparation) {
        return run(identity,message,summary,trace,boundTools,accountContext,transferContext,transferPreparation,null);
    }

    public BankingAgentState run(BankingAgentState.Identity identity, String message, String summary, String trace, com.minibank.ai.tools.BankingToolsFactory.ReadOnlyTools boundTools, AccountAgent.Context accountContext, TransferAgent.Context transferContext, Function<BankingAgentState, Map<String, Object>> transferPreparation, Function<BankingAgentState, Map<String,Object>> knowledgeRetrieval) {
        return run(identity,message,summary,trace,boundTools,accountContext,transferContext,transferPreparation,knowledgeRetrieval,null,"");
    }

    public BankingAgentState run(BankingAgentState.Identity identity, String message, String summary, String trace, com.minibank.ai.tools.BankingToolsFactory.ReadOnlyTools boundTools, AccountAgent.Context accountContext, TransferAgent.Context transferContext, Function<BankingAgentState, Map<String, Object>> transferPreparation, Function<BankingAgentState, Map<String,Object>> knowledgeRetrieval, Function<BankingAgentState, Map<String,Object>> memory, String recentMessages) {
        try {
            var graph = new StateGraph<BankingAgentState>(data -> new BankingAgentState(data, identity));
            graph.addNode("supervisor", node_async(s -> guarded("supervisor", s, supervisor::apply)));
            Map<String, String> routes = new LinkedHashMap<>();
            for (Intent intent : Intent.values()) {
                String name = intent.name();
                routes.put(name, name);
                graph.addNode(name, node_async(s -> guarded(name, s, agents::apply))).addEdge(name, "tool_retriever");
            }
            graph.addNode("tool_retriever", node_async(s -> guarded("tool_retriever", s, state -> state.selectedAgent() == Intent.MEMORY && memory != null ? memory.apply(state) : state.selectedAgent() == Intent.KNOWLEDGE && knowledgeRetrieval != null ? knowledgeRetrieval.apply(state) : state.selectedAgent() == Intent.TRANSFER && transferPreparation != null ? transferPreparation.apply(state) : boundTools == null ? tools.apply(state) : tools.apply(state, boundTools))));
            graph.addNode("response", node_async(s -> guarded("response", s, response::apply)));
            graph.addEdge(StateGraph.START, "supervisor");
            graph.addConditionalEdges("supervisor", edge_async(s -> s.selectedAgent().name()), routes);
            graph.addConditionalEdges("tool_retriever", edge_async(s -> !s.error().isEmpty() || s.cursor() >= s.intents().size() ? "DONE" : "NEXT"), Map.of("DONE", "response", "NEXT", "supervisor"));
            graph.addEdge("response", StateGraph.END);
            var initial = new HashMap<>(BankingAgentState.initial(identity, message, summary, trace));
            initial.put("accountContext", accountContext);
            initial.put("transferContext", transferContext);
            initial.put("recentMessages", recentMessages);
            return graph.compile(CompileConfig.builder().recursionLimit(16).build()).invoke(initial).orElseThrow();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Graph execution failed", e);
        }
    }

    public static Map<String, Object> safePatch(Map<String, Object> patch) {
        if (patch.keySet().stream().anyMatch(PROTECTED::contains))
            throw new SecurityException("Node attempted to replace authenticated state");
        return Map.copyOf(patch);
    }

    private Map<String, Object> guarded(String node, BankingAgentState state, Function<BankingAgentState, Map<String, Object>> action) {
        long started = System.nanoTime();
        Map<String, Object> patch;
        try {
            if (state.steps() >= 12) throw new IllegalStateException("Graph step limit reached");
            patch = safePatch(action.apply(state));
        } catch (Exception failure) {
            patch = new HashMap<>();
            patch.put("error", failure instanceof SecurityException ? "UNSAFE_STATE_UPDATE" : "NODE_FAILED");
            if (node.equals("supervisor")) {
                patch.put("selectedAgent", Intent.UNSUPPORTED);
                patch.put("detectedIntent", List.of(Intent.UNSUPPORTED));
            }
            if (node.equals("response"))
                patch.put("response", "Unable to complete this request. No banking action was performed.");
        }
        var result = new HashMap<>(patch);
        result.put("steps", state.steps() + 1);
        String outcome = result.containsKey("error") || !state.error().isEmpty() ? "error" : "success";
        io.micrometer.core.instrument.Metrics.timer("minibank.ai.graph.node.duration", "node", node, "outcome", outcome).record(System.nanoTime() - started, java.util.concurrent.TimeUnit.NANOSECONDS);
        org.slf4j.LoggerFactory.getLogger(GraphFactory.class).atInfo().addKeyValue("traceId", state.traceId()).addKeyValue("node", node).addKeyValue("intent", state.selectedAgent().name()).addKeyValue("outcome", result.containsKey("error") || !state.error().isEmpty() ? "ERROR" : "COMPLETED").log("AI graph node completed");
        return Map.copyOf(result);
    }
}
