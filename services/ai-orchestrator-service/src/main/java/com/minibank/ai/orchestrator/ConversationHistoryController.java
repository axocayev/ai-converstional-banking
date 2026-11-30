package com.minibank.ai.orchestrator;

import java.util.*;

import com.minibank.ai.orchestrator.graph.*;
import com.minibank.foundation.ApiProblem;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/ai/sessions")
@PreAuthorize("hasRole('CUSTOMER')")
public class ConversationHistoryController {
    private final GraphSessionStore sessions;
    private final TrustedIdentityResolver identities;

    public ConversationHistoryController(GraphSessionStore sessions, TrustedIdentityResolver identities) {
        this.sessions = sessions;
        this.identities = identities;
    }

    private UUID customer(Jwt user) {
        UUID id = identities.customerId(user);
        if (id == null) throw new ApiProblem(403, "CUSTOMER_REQUIRED", "Customer context required");
        return id;
    }

    @GetMapping
    public List<GraphSessionStore.SessionView> list(@AuthenticationPrincipal Jwt user) {
        return sessions.list(user.getSubject(), customer(user));
    }

    @GetMapping("/{id}/messages")
    public List<GraphSessionStore.MessageView> messages(@PathVariable UUID id, @AuthenticationPrincipal Jwt user) {
        return sessions.messages(id, user.getSubject(), customer(user));
    }
}
