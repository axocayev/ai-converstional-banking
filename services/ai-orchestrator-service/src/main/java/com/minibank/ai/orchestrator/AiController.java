package com.minibank.ai.orchestrator;

import com.minibank.ai.*;
import com.minibank.foundation.ApiProblem;

import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;

@org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('CUSTOMER','BANK_OPERATOR','ADMIN')")
@RestController
@RequestMapping("/api/v1/ai")
public class AiController {
    private final com.minibank.ai.orchestrator.graph.GraphConversationService service;
    private final ModelHealth health;
    private final JdbcTemplate jdbc;
    private final String modelId;

    public AiController(com.minibank.ai.orchestrator.graph.GraphConversationService service, ModelHealth health, JdbcTemplate jdbc, @org.springframework.beans.factory.annotation.Value("${AI_CHAT_MODEL:qwen3:8b}") String modelId) {
        this.modelId = modelId;
        this.service = service;
        this.health = health;
        this.jdbc = jdbc;
    }

    @GetMapping("/health")
    public ResponseEntity<?> health() {
        boolean up = health.health().getStatus().getCode().equals("UP");
        return ResponseEntity.status(up ? 200 : 503).body(java.util.Map.of("status", up ? "UP" : "DOWN", "model", modelId));
    }

    @PostMapping("/chat")
    public ConversationResponse chat(@RequestBody ConversationRequest request, @AuthenticationPrincipal Jwt user) {
        if (request.message() == null || request.message().isBlank() || request.message().length() > 4000)
            throw new ApiProblem(400, "INVALID_MESSAGE", "Message must contain 1–4000 characters");
        if (request.message().matches("(?is).*\\bBearer\\s+\\S+.*") || request.message().matches("(?s).*eyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+.*"))
            throw new ApiProblem(400, "SECRET_IN_MESSAGE", "Remove authentication tokens from your message");
        if (!health.health().getStatus().getCode().equals("UP"))
            throw new ApiProblem(503, "MODEL_NOT_READY", "Model capability checks have not passed");
        String correlation = org.slf4j.MDC.get("correlationId");
        if (correlation == null) correlation = UUID.randomUUID().toString();
        String outcome = "FAILED";
        try {
            var result = service.answer(request.conversationId(), user, request.message(), correlation);
            outcome = result.error().isEmpty() ? "COMPLETED" : "GRAPH_FAILED";
            return new ConversationResponse(result.identity().sessionId(), result.<String>value("response").orElseThrow(), modelId, correlation, result.accountAnswer(),result.transferAction(),result.<UUID>value("assistantMessageId").orElseThrow(),result.<AnswerVerification>value("knowledgeVerification").orElse(null));
        } finally {
            jdbc.update("insert into ai_invocation_audit(id,actor_subject,correlation_id,outcome,occurred_at) values(?,?,?,?,CURRENT_TIMESTAMP)", UUID.randomUUID(), user.getSubject(), correlation, outcome);
        }
    }
}
