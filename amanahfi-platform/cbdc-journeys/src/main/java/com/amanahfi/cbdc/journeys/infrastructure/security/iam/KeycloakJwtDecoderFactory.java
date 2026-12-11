package com.amanahfi.cbdc.journeys.infrastructure.security.iam;

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import java.util.List;

/**
 * Spring Security resource-server JWT decoder for Keycloak realm tokens: JWKS signature check
 * (FAPI algorithms only), issuer, audience, subject and exp/nbf validation.
 */
public final class KeycloakJwtDecoderFactory {

    private KeycloakJwtDecoderFactory() {
    }

    public static JwtDecoder create(CbdcIamProperties props, String expectedIssuer, String expectedAudience) {
        String jwks = props.effectiveJwkSetUri();
        if (jwks.isBlank()) {
            throw new IllegalStateException("amanahfi.cbdc.journeys.iam.issuer-uri or jwk-set-uri must be set when IAM is enabled (fail-closed)");
        }
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwks)
                .jwsAlgorithms(algs -> props.getAllowedAlgorithms().forEach(a -> algs.add(SignatureAlgorithm.from(a))))
                .build();
        decoder.setJwtValidator(validator(expectedIssuer, expectedAudience));
        return decoder;
    }

    public static OAuth2TokenValidator<Jwt> validator(String expectedIssuer, String expectedAudience) {
        if (expectedIssuer == null || expectedIssuer.isBlank() || expectedAudience == null || expectedAudience.isBlank()) {
            throw new IllegalArgumentException("expected issuer and audience are required");
        }
        OAuth2TokenValidator<Jwt> audience = jwt -> {
            List<String> aud = jwt.getAudience();
            return aud != null && aud.contains(expectedAudience)
                    ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "audience mismatch", null));
        };
        OAuth2TokenValidator<Jwt> subject = jwt -> {
            String sub = jwt.getClaimAsString(JwtClaimNames.SUB);
            return sub != null && !sub.isBlank()
                    ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "sub claim missing", null));
        };
        return new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(expectedIssuer), audience, subject);
    }
}
