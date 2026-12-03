package com.minibank.ai.orchestrator.memory;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import com.minibank.ai.orchestrator.graph.TrustedIdentityResolver;
import com.minibank.ai.orchestrator.memory.MemoryStore.*;
import com.minibank.foundation.ApiProblem;

@RestController
@RequestMapping("/api/v1/ai/memory")
@PreAuthorize("hasRole('CUSTOMER')")
public class MemoryController {
    public record OptionsRequest(@NotNull Boolean shortTerm, @NotNull Boolean longTerm, @NotNull Boolean semantic, @NotNull Boolean episodic) {}
    public record Overview(Options options, List<Fact> facts, List<Episode> episodes, boolean preferredAccountSaved) {}

    private final MemoryStore store;
    private final TrustedIdentityResolver identities;

    public MemoryController(MemoryStore store, TrustedIdentityResolver identities) {
        this.store = store;
        this.identities = identities;
    }

    private Owner owner(Jwt user) {
        UUID customer = identities.customerId(user);
        if (customer == null) throw new ApiProblem(403, "CUSTOMER_REQUIRED", "Customer context required");
        return new Owner(user.getSubject(), customer);
    }

    @GetMapping
    public Overview overview(@AuthenticationPrincipal Jwt user) {
        var owner = owner(user);
        return new Overview(store.options(owner), store.facts(owner), store.episodes(owner, null, 10), store.preferences(owner).accountId() != null);
    }

    @PutMapping("/options")
    public Options options(@RequestBody @Valid OptionsRequest request, @AuthenticationPrincipal Jwt user) {
        var options = new Options(request.shortTerm(), request.longTerm(), request.semantic(), request.episodic());
        store.saveOptions(owner(user), options);
        return options;
    }

    @DeleteMapping("/facts/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteFact(@PathVariable UUID id, @AuthenticationPrincipal Jwt user) {
        if (!store.deleteFact(owner(user), id)) throw new ApiProblem(404, "MEMORY_NOT_FOUND", "Memory not found");
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clear(@AuthenticationPrincipal Jwt user) {
        store.clear(owner(user));
    }
}
