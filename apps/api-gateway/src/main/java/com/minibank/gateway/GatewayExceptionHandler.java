package com.minibank.gateway;

import org.slf4j.LoggerFactory;
import org.springframework.boot.webflux.error.ErrorWebExceptionHandler;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import tools.jackson.databind.ObjectMapper;

@Component
@Order(-2)
public class GatewayExceptionHandler implements ErrorWebExceptionHandler {
    private final ObjectMapper mapper;
    public GatewayExceptionHandler(ObjectMapper mapper) { this.mapper = mapper; }
    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable ex) {
        if (exchange.getResponse().isCommitted()) return Mono.error(ex);
        HttpStatus status = ex instanceof ResponseStatusException r
                ? HttpStatus.valueOf(r.getStatusCode().value()) : HttpStatus.BAD_GATEWAY;
        if (status.is5xxServerError()) LoggerFactory.getLogger(getClass()).error("Gateway request failed", ex);
        return GatewayErrors.write(exchange, mapper, status,
                status.is5xxServerError() ? "UPSTREAM_FAILURE" : "REQUEST_REJECTED",
                status.is5xxServerError() ? "Upstream service unavailable" : status.getReasonPhrase());
    }
}
