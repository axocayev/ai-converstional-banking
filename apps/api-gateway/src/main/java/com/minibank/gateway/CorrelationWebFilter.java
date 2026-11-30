package com.minibank.gateway;

import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationWebFilter implements WebFilter {
    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String incoming = exchange.getRequest().getHeaders().getFirst("X-Correlation-ID");
        String id = incoming != null && incoming.matches("[a-zA-Z0-9_-]{1,64}")
                ? incoming : UUID.randomUUID().toString();
        exchange.getAttributes().put("correlationId", id);
        exchange.getResponse().beforeCommit(() -> {
            exchange.getResponse().getHeaders().set("X-Correlation-ID", id);
            return Mono.empty();
        });
        var forwarded = exchange.mutate().request(r -> r.headers(h -> h.set("X-Correlation-ID", id))).build();
        return chain.filter(forwarded).doFinally(signal -> LoggerFactory.getLogger(getClass()).atInfo()
                .addKeyValue("correlationId", id)
                .addKeyValue("method", exchange.getRequest().getMethod().name())
                .addKeyValue("status", exchange.getResponse().getStatusCode())
                .log("HTTP request completed"));
    }
}
