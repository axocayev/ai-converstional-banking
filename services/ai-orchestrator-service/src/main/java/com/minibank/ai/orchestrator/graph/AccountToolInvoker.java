package com.minibank.ai.orchestrator.graph;

import java.util.*;

import com.minibank.ai.tools.AccountTools;
import dev.langchain4j.agent.tool.*;
import dev.langchain4j.data.message.*;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.service.tool.DefaultToolExecutor;
import tools.jackson.databind.*;

/**
 * One bounded model tool call per read. Only the server-selected method/arguments may execute.
 */
public final class AccountToolInvoker {
    private final ChatModel model;
    private final ObjectMapper json = new ObjectMapper();

    public AccountToolInvoker(ChatModel model) {
        this.model = model;
    }

    public JsonNode invoke(AccountTools tools, String name, Map<String, Object> arguments) {
        var canonical = ToolExecutionRequest.builder().name(name).arguments(json.writeValueAsString(arguments)).build();
        var specifications = ToolSpecifications.toolSpecificationsFrom(tools).stream().filter(s -> s.name().equals(name)).toList();
        if (specifications.size() != 1) throw new SecurityException("Account tool is not allowlisted");
        ToolExecutionRequest selected = canonical;
        if (model != null) try {
            var response = model.chat(ChatRequest.builder().messages(SystemMessage.from("Call exactly the supplied read-only tool with the supplied arguments. Do not provide an answer or modify arguments. You receive no identity or credentials."), UserMessage.from(json.writeValueAsString(Map.of("tool", name, "arguments", arguments)))).toolSpecifications(specifications).build());
            var calls = response.aiMessage().toolExecutionRequests();
            if (calls != null && calls.size() == 1 && name.equals(calls.getFirst().name()) && calls.getFirst().arguments() != null && calls.getFirst().arguments().length() <= 1024 && json.readTree(canonical.arguments()).equals(json.readTree(calls.getFirst().arguments())))
                selected = calls.getFirst();
            // Malformed, invented or out-of-policy model output never executes; use the exact safe server read.
        } catch (
            RuntimeException unavailable) {/* The deterministic read remains safe when inference is unavailable. */}
        return json.valueToTree(new DefaultToolExecutor(tools, selected).executeWithContext(selected, null).result());
    }
}
