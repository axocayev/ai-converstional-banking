package com.minibank.foundation;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class InternalClientsTest {
    @Test
    void clientCredentialsUseNarrowScopesCacheTokensAndForwardCorrelation() throws Exception {
        var tokenRequests = new CopyOnWriteArrayList<String>();
        var secret = UUID.randomUUID().toString();
        var customerId = UUID.randomUUID();
        var accountId = UUID.randomUUID();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String basic = "Basic " + java.util.Base64.getEncoder().encodeToString(("card-service:" + secret).getBytes(StandardCharsets.UTF_8));
        server.createContext("/token", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            tokenRequests.add(body);
            if (!basic.equals(exchange.getRequestHeaders().getFirst("Authorization")) || !body.contains("grant_type=client_credentials")) {
                respond(exchange, 401, "{}"); return;
            }
            String token = body.contains("internal%3Acustomers%3Aresolve") ? "identity-only-token" : "ownership-only-token";
            respond(exchange, 200, "{\"access_token\":\"" + token + "\",\"token_type\":\"Bearer\",\"expires_in\":300}");
        });
        server.createContext("/internal/v1/customer-identities/resolve", exchange -> {
            if (!"Bearer identity-only-token".equals(exchange.getRequestHeaders().getFirst("Authorization"))
                    || !"internal-test".equals(exchange.getRequestHeaders().getFirst("X-Correlation-ID"))) {
                respond(exchange, 403, "{}"); return;
            }
            respond(exchange, 200, "{\"customerId\":\"" + customerId + "\"}");
        });
        server.createContext("/internal/v1/accounts/", exchange -> {
            if (!"Bearer ownership-only-token".equals(exchange.getRequestHeaders().getFirst("Authorization"))
                    || !"Bearer delegated-test-token".equals(exchange.getRequestHeaders().getFirst("X-Customer-Authorization"))) {
                respond(exchange, 403, "{}"); return;
            }
            respond(exchange, 404, "{}");
        });
        server.start();
        try (var ignored = MDC.putCloseable("correlationId", "internal-test")) {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            var configuration = new InternalClientsConfiguration();
            var tokens = configuration.internalTokens("card-service", secret, base + "/token");
            var identities = configuration.customerIdentities(tokens, base);
            assertEquals(customerId, identities.resolve("alice"));
            assertEquals(customerId, identities.resolve("alice"));
            assertEquals(1, tokenRequests.size());
            var userJwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("delegated-test-token").header("alg","RS256").subject("alice").build();
            org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                    new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(userJwt));
            var ownership = configuration.accountOwnership(tokens, base);
            var failure = assertThrows(ApiProblem.class, () -> ownership.requireOwned(accountId));
            assertEquals(404, failure.status());
            assertEquals(2, tokenRequests.size());
            assertTrue(tokenRequests.get(0).contains("scope=internal%3Acustomers%3Aresolve"));
            assertTrue(tokenRequests.get(1).contains("scope=internal%3Aaccounts%3Aownership"));
            assertFalse(tokenRequests.get(0).contains("alice"));
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
            server.stop(0);
        }
    }
    @Test
    void propagatesCustomerBlockingAndMissingProfilesButNotOtherUpstreamErrors() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/token", exchange -> respond(exchange, 200,
                "{\"access_token\":\"opaque-test-token\",\"token_type\":\"Bearer\",\"expires_in\":300}"));
        server.createContext("/internal/v1/customer-identities/resolve", exchange -> {
            String query = exchange.getRequestURI().getQuery();
            int status = query.contains("blocked") ? 403 : query.contains("missing") ? 404 : 500;
            String code = status == 404 ? "CUSTOMER_NOT_FOUND" : "CUSTOMER_BLOCKED";
            respond(exchange, status, "{\"status\":" + status + ",\"code\":\"" + code + "\",\"message\":\"upstream message\"}");
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            var config = new InternalClientsConfiguration();
            var resolver = config.customerIdentities(config.internalTokens("account-service", UUID.randomUUID().toString(), base + "/token"), base);
            var blocked = assertThrows(ApiProblem.class, () -> resolver.resolve("blocked"));
            assertEquals(403, blocked.status()); assertEquals("CUSTOMER_BLOCKED", blocked.code());
            var missing = assertThrows(ApiProblem.class, () -> resolver.resolve("missing"));
            assertEquals(404, missing.status()); assertEquals("CUSTOMER_NOT_FOUND", missing.code());
            assertEquals(503, assertThrows(ResponseStatusException.class, () -> resolver.resolve("unavailable")).getStatusCode().value());
        } finally { server.stop(0); }
    }
    private static void respond(HttpExchange exchange, int status, String json) throws java.io.IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var output = exchange.getResponseBody()) { output.write(bytes); }
    }
}
