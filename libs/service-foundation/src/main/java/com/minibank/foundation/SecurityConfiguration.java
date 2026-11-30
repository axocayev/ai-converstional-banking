package com.minibank.foundation;

import java.io.IOException;
import com.minibank.security.AccessPolicy;
import com.minibank.security.JwtValidation;
import com.minibank.security.KeycloakAuthorities;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import java.util.Map;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableMethodSecurity
public class SecurityConfiguration {
    @Bean
    JwtDecoder jwtDecoder(@Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String issuer,
                          @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") String jwks,
                          @Value("${JWT_AUDIENCE:minibank-api}") String audience,
                          @Value("${spring.application.name}") String internalAudience) {
        var decoder = NimbusJwtDecoder.withJwkSetUri(jwks).build();
        decoder.setJwtValidator(JwtValidation.validator(issuer, audience, internalAudience));
        return decoder;
    }
    @Bean
    SecurityFilterChain security(HttpSecurity http, ObjectMapper mapper, JwtDecoder decoder, @Value("${spring.application.name}") String serviceName) throws Exception {
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(new KeycloakAuthorities());
        return http.addFilterBefore(new AiDelegationFilter(decoder,serviceName), org.springframework.security.web.access.intercept.AuthorizationFilter.class).csrf(c -> c.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a.requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .anyRequest().access((authentication, context) -> {
                            var principal = authentication.get();
                            boolean allowed = principal instanceof JwtAuthenticationToken token
                                    && AccessPolicy.allow(token.getToken(), context.getRequest().getMethod(),
                                            context.getRequest().getRequestURI(), true);
                            return new AuthorizationDecision(allowed);
                        }))
                .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(converter)).authenticationEntryPoint((req, res, ex) ->
                        write(mapper, req, res, 401, "UNAUTHORIZED", "A valid bearer token is required")))
                .exceptionHandling(e -> e.authenticationEntryPoint((req, res, ex) ->
                        write(mapper, req, res, 401, "UNAUTHORIZED", "A valid bearer token is required"))
                        .accessDeniedHandler((req, res, ex) ->
                        write(mapper, req, res, 403, "FORBIDDEN", "Access denied")))
                .build();
    }
    private void write(ObjectMapper mapper, HttpServletRequest req, HttpServletResponse res,
                       int status, String code, String message) throws IOException {
        res.setStatus(status);
        if (status == 401) res.setHeader("WWW-Authenticate", "Bearer");
        res.setContentType("application/json");
        res.getWriter().write(mapper.writeValueAsString(ApiError.of(status, code, message,
                req.getRequestURI(), (String) req.getAttribute(CorrelationFilter.HEADER), Map.of())));
    }
}
