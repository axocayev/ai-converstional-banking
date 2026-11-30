package com.minibank.gateway;

import java.time.Instant;
import java.util.Set;
import com.minibank.security.testing.JwtFixture;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(GatewaySmokeTest.Keys.class)
class GatewaySmokeTest {
    @TestConfiguration
    static class Keys {
        @Bean @Primary ReactiveJwtDecoder fixtureDecoder() {
            var decoder = JwtFixture.decoder("");
            return token -> Mono.fromCallable(() -> decoder.decode(token));
        }
    }
    @LocalServerPort int port;
    @Test
    void healthAuthenticationAndAuthorizationAreDistinct() {
        var client = WebTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
        client.get().uri("/actuator/health").exchange().expectStatus().isOk();
        for (String resource : new String[]{"customers", "accounts", "cards", "transfers", "loans", "deposits"}) {
            client.get().uri("/api/v1/" + resource).exchange().expectStatus().isUnauthorized();
            for (String token : java.util.List.of("invalid",
                    JwtFixture.token("alice", "CUSTOMER", Set.of(), Set.of(), "wrong-api", "internet-banking", Instant.now().plusSeconds(300)),
                    JwtFixture.token("alice", "CUSTOMER", Set.of(), Set.of(), "minibank-api", "internet-banking", Instant.now().minusSeconds(300)))) {
                client.get().uri("/api/v1/" + resource).headers(h -> h.setBearerAuth(token))
                        .header("X-Correlation-ID", "gateway-security").exchange().expectStatus().isUnauthorized()
                        .expectHeader().valueEquals("X-Correlation-ID", "gateway-security");
            }
        }
        client.get().uri("/api/v1/accounts").headers(h -> h.setBearerAuth(JwtFixture.operator())).exchange()
                .expectStatus().isForbidden().expectBody().jsonPath("$.code").isEqualTo("FORBIDDEN");
        client.get().uri("/internal/v1/customer-identities/resolve?subject=alice")
                .headers(h -> h.setBearerAuth(JwtFixture.customer("alice"))).exchange().expectStatus().isForbidden();
        client.get().uri("/api/v1/loans/review").headers(h -> h.setBearerAuth(JwtFixture.customer("alice")))
                .exchange().expectStatus().isForbidden();
    }
}
