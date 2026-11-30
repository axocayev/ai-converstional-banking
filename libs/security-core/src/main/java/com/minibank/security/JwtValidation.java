package com.minibank.security;

import java.util.List;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidators;

public final class JwtValidation {
    public static OAuth2TokenValidator<Jwt> validator(String issuer, String publicAudience, String internalAudience) {
        OAuth2TokenValidator<Jwt> claims = jwt -> {
            String requiredAudience = KeycloakAuthorities.roles(jwt).contains("SERVICE") ? internalAudience : publicAudience;
            boolean valid = jwt.getSubject() != null && !jwt.getSubject().isBlank() && jwt.getSubject().length() <= 255
                    && jwt.getExpiresAt() != null && jwt.getIssuedAt() != null
                    && requiredAudience != null && !requiredAudience.isBlank() && jwt.getAudience() != null && jwt.getAudience().contains(requiredAudience);
            return valid ? OAuth2TokenValidatorResult.success() : OAuth2TokenValidatorResult.failure(
                    new OAuth2Error("invalid_token", "Required identity, lifetime or audience claim is invalid", null));
        };
        return new DelegatingOAuth2TokenValidator<>(List.of(JwtValidators.createDefaultWithIssuer(issuer), claims));
    }
    private JwtValidation() {}
}
