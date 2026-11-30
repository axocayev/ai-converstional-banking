package com.minibank.gateway;

import java.time.Instant;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import tools.jackson.databind.ObjectMapper;

final class GatewayErrors {
    record Error(Instant timestamp, int status, String code, String message, String path,
                 String correlationId, Map<String, String> fieldErrors) {}
    static Mono<Void> write(ServerWebExchange exchange, ObjectMapper mapper, HttpStatus status,
                            String code, String message) {
        var response = exchange.getResponse();
        response.setStatusCode(status);
        if (status == HttpStatus.UNAUTHORIZED) response.getHeaders().set("WWW-Authenticate", "Bearer");
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        var error = new Error(Instant.now(), status.value(), code, message,
                exchange.getRequest().getPath().value(), exchange.getAttribute("correlationId"), Map.of());
        return response.writeWith(Mono.just(response.bufferFactory().wrap(mapper.writeValueAsBytes(error))));
    }
    private GatewayErrors() {}
}
