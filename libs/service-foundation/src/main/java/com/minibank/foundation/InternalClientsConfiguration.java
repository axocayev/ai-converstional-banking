package com.minibank.foundation;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.InMemoryOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

@Configuration
@ConditionalOnProperty(name = "minibank.identity.remote", havingValue = "true")
public class InternalClientsConfiguration {
    public record IdentityResponse(UUID customerId) {}

    @Bean
    InternalTokenProvider internalTokens(@Value("${INTERNAL_CLIENT_ID:}") String clientId,
                                         @Value("${INTERNAL_CLIENT_SECRET:}") String secret,
                                         @Value("${OAUTH_TOKEN_URI:http://localhost:8180/realms/minibank/protocol/openid-connect/token}") String tokenUri) {
        if (clientId.isBlank() || secret.isBlank()) throw new IllegalStateException("Internal OAuth client credentials must be configured");
        return new InternalTokenProvider(clientId, secret, tokenUri);
    }
    @Bean
    CustomerIdentityResolver customerIdentities(InternalTokenProvider tokens,
                                                @Value("${CUSTOMER_SERVICE_URL:http://localhost:8081}") String url) {
        var client = client(url);
        return subject -> {
            try {
                var result = client.get().uri(uri -> uri.path("/internal/v1/customer-identities/resolve")
                                .queryParam("subject", subject).build())
                        .headers(h -> { h.setBearerAuth(tokens.token("identity")); correlation(h); })
                        .retrieve().body(IdentityResponse.class);
                if (result == null || result.customerId() == null) throw new IllegalStateException("Identity response missing");
                return result.customerId();
            } catch (RestClientResponseException ex) {
                throw customerFailure(ex);
            } catch (Exception ex) {
                // Never fall back to a caller-supplied identifier or a deterministic guess.
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Customer identity service unavailable");
            }
        };
    }
    @Bean
    AccountOwnershipClient accountOwnership(InternalTokenProvider tokens,
                                            @Value("${ACCOUNT_SERVICE_URL:http://localhost:8082}") String url) {
        var client = client(url);
        return accountId -> {
            try {
                client.get().uri("/internal/v1/accounts/{id}/ownership", accountId)
                        .headers(h -> {
                            h.setBearerAuth(tokens.token("ownership")); correlation(h);
                            var principal = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
                            if (!(principal instanceof org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken user))
                                throw new ApiProblem(401,"UNAUTHORIZED","A delegated customer access token is required");
                            h.set("X-Customer-Authorization", "Bearer " + user.getToken().getTokenValue());
                        })
                        .retrieve().toBodilessEntity();
            } catch (ApiProblem ex) { throw ex; }
            catch (RestClientResponseException ex) {
                if (ex.getStatusCode().value() == 404) throw new ApiProblem(404,"ACCOUNT_NOT_FOUND","Account not found");
                if (ex.getStatusCode().value() == 403) throw new ApiProblem(403,"FORBIDDEN","Account authorization denied");
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Account authorization service unavailable");
            } catch (Exception ex) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Account authorization service unavailable");
            }
        };
    }
    private static RuntimeException customerFailure(RestClientResponseException ex) {
        ApiError error;
        try { error = ex.getResponseBodyAs(ApiError.class); }
        catch (RuntimeException malformed) { return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Customer identity service unavailable"); }
        if (error != null && ex.getStatusCode().value() == 403 && "CUSTOMER_BLOCKED".equals(error.code())) {
            return new ApiProblem(403, "CUSTOMER_BLOCKED", "Customer is blocked");
        }
        if (error != null && ex.getStatusCode().value() == 404 && "CUSTOMER_NOT_FOUND".equals(error.code())) {
            return new ApiProblem(404, "CUSTOMER_NOT_FOUND", "Customer profile not found");
        }
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Customer identity service unavailable");
    }
    @Bean
    CustomerEligibilityClient customerEligibility(InternalTokenProvider tokens,
                                                  @Value("${CUSTOMER_SERVICE_URL:http://localhost:8081}") String url) {
        var rest = client(url);
        return id -> {
            try {
                var result = rest.get().uri("/internal/v1/customers/{id}/eligibility", id)
                        .headers(h -> { h.setBearerAuth(tokens.token("eligibility")); correlation(h); })
                        .retrieve().body(CustomerEligibility.class);
                if (result == null || !id.equals(result.customerId())) throw new IllegalStateException("Invalid eligibility response");
                if (!result.eligible()) {
                    if ("CUSTOMER_BLOCKED".equals(result.reason())) throw new ApiProblem(403, "CUSTOMER_BLOCKED", "Customer is blocked");
                    throw new IllegalStateException("Unsupported eligibility decision");
                }
            } catch (ApiProblem ex) { throw ex; }
            catch (RestClientResponseException ex) { throw customerFailure(ex); }
            catch (Exception ex) { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Customer eligibility service unavailable"); }
        };
    }
    public record CustomerEligibility(UUID customerId, String status, boolean eligible, String reason, java.time.Instant evaluatedAt) {}
    private static RestClient client(String baseUrl) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(5));
        return RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }
    private static void correlation(org.springframework.http.HttpHeaders headers) {
        String id = org.slf4j.MDC.get("correlationId");
        if (id != null) headers.set(CorrelationFilter.HEADER, id);
    }

    /** Spring OAuth client handles client credentials, expiry, and in-memory token caching. */
    public static final class InternalTokenProvider {
        private final AuthorizedClientServiceOAuth2AuthorizedClientManager manager;
        InternalTokenProvider(String clientId, String secret, String tokenUri) {
            var registrations = new InMemoryClientRegistrationRepository(List.of(
                    registration("loan-posting", "internal:accounts:loans:disburse", clientId, secret, tokenUri),
                    registration("loan-eligibility", "internal:accounts:loans:validate", clientId, secret, tokenUri),
                    registration("deposit-posting", "internal:accounts:deposits:fund", clientId, secret, tokenUri),
                    registration("deposit-eligibility", "internal:accounts:deposits:validate", clientId, secret, tokenUri),
                    registration("transfer-posting", "internal:accounts:transfers:post", clientId, secret, tokenUri),
                    registration("operation-read", "internal:accounts:operations:read", clientId, secret, tokenUri),
                    registration("card-eligibility", "internal:accounts:cards:validate", clientId, secret, tokenUri),
                    registration("identity", "internal:customers:resolve", clientId, secret, tokenUri),
                    registration("ownership", "internal:accounts:ownership", clientId, secret, tokenUri),
                    registration("eligibility", "internal:customers:eligibility", clientId, secret, tokenUri)));
            manager = new AuthorizedClientServiceOAuth2AuthorizedClientManager(registrations,
                    new InMemoryOAuth2AuthorizedClientService(registrations));
            manager.setAuthorizedClientProvider(OAuth2AuthorizedClientProviderBuilder.builder().clientCredentials().build());
        }
        private static ClientRegistration registration(String name, String scope, String clientId, String secret, String uri) {
            return ClientRegistration.withRegistrationId(name).clientId(clientId).clientSecret(secret)
                    .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                    .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS).tokenUri(uri).scope(scope).build();
        }
        public synchronized String token(String registration) {
            var client = manager.authorize(OAuth2AuthorizeRequest.withClientRegistrationId(registration).principal("internal-service").build());
            if (client == null) throw new IllegalStateException("Service authorization failed");
            return client.getAccessToken().getTokenValue();
        }
    }
}
