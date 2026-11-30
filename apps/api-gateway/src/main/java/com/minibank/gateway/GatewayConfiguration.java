package com.minibank.gateway;

import org.springframework.context.annotation.Bean;
import com.minibank.security.AccessPolicy;
import com.minibank.security.JwtValidation;
import com.minibank.security.KeycloakAuthorities;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverterAdapter;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import tools.jackson.databind.ObjectMapper;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.security.web.server.savedrequest.NoOpServerRequestCache;

@Configuration
public class GatewayConfiguration {
    @Bean
    ReactiveJwtDecoder jwtDecoder(@Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String issuer,
                                  @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") String jwks,
                                  @Value("${JWT_AUDIENCE:minibank-api}") String audience) {
        var decoder = NimbusReactiveJwtDecoder.withJwkSetUri(jwks).build();
        // The edge has no internal audience: service credentials never authenticate here.
        decoder.setJwtValidator(JwtValidation.validator(issuer, audience, ""));
        return decoder;
    }
    @Bean
    SecurityWebFilterChain security(ServerHttpSecurity http, ObjectMapper mapper) {
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(new KeycloakAuthorities());
        return http.csrf(c -> c.disable())
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
                .requestCache(c -> c.requestCache(NoOpServerRequestCache.getInstance()))
                .authorizeExchange(a -> a.pathMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .anyExchange().access((authentication, context) -> authentication.<AuthorizationResult>map(principal ->
                                new AuthorizationDecision(principal instanceof JwtAuthenticationToken token
                                        && AccessPolicy.allow(token.getToken(), context.getExchange().getRequest().getMethod().name(),
                                                context.getExchange().getRequest().getPath().value(), false)))
                                .defaultIfEmpty(new AuthorizationDecision(false))))
                .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(new ReactiveJwtAuthenticationConverterAdapter(converter))).authenticationEntryPoint((exchange, ex) ->
                        GatewayErrors.write(exchange, mapper, HttpStatus.UNAUTHORIZED,
                                "UNAUTHORIZED", "A valid bearer token is required")))
                .exceptionHandling(e -> e.authenticationEntryPoint((exchange, ex) ->
                        GatewayErrors.write(exchange, mapper, HttpStatus.UNAUTHORIZED,
                                "UNAUTHORIZED", "A valid bearer token is required"))
                        .accessDeniedHandler((exchange, ex) -> GatewayErrors.write(exchange, mapper,
                                HttpStatus.FORBIDDEN, "FORBIDDEN", "Access denied")))
                .build();
    }
}
