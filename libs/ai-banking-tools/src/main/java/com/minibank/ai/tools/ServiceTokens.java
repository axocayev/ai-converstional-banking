package com.minibank.ai.tools;

import java.util.*;

import org.springframework.security.oauth2.client.*;
import org.springframework.security.oauth2.client.registration.*;
import org.springframework.security.oauth2.core.*;

public final class ServiceTokens {
    private final AuthorizedClientServiceOAuth2AuthorizedClientManager manager;

    public ServiceTokens(String clientId, String secret, String tokenUri) {
        if (!"ai-orchestrator-service".equals(clientId) || secret == null || secret.isBlank())
            throw new IllegalArgumentException("AI service credentials required");
        Set<String> scopes = new LinkedHashSet<>();
        scopes.add("ai:customer:context");
        for (var method : ToolAuthorizationPolicy.Method.values()) scopes.add(method.scope);
        var registrations = scopes.stream().map(scope -> ClientRegistration.withRegistrationId(scope).clientId(clientId).clientSecret(secret).clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC).authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS).tokenUri(tokenUri).scope(scope).build()).toList();
        var repository = new InMemoryClientRegistrationRepository(registrations);
        manager = new AuthorizedClientServiceOAuth2AuthorizedClientManager(repository, new InMemoryOAuth2AuthorizedClientService(repository));
        manager.setAuthorizedClientProvider(OAuth2AuthorizedClientProviderBuilder.builder().clientCredentials().build());
    }

    public synchronized String token(String scope) {
        var client = manager.authorize(OAuth2AuthorizeRequest.withClientRegistrationId(scope).principal("ai-banking-tools").build());
        if (client == null) throw new IllegalStateException("Service token unavailable");
        return client.getAccessToken().getTokenValue();
    }
}
