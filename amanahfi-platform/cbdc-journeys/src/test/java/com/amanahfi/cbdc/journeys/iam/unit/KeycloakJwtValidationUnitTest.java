package com.amanahfi.cbdc.journeys.iam.unit;

import com.amanahfi.cbdc.journeys.infrastructure.security.iam.CbdcIamProperties;
import com.amanahfi.cbdc.journeys.infrastructure.security.iam.KeycloakJwtDecoderFactory;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Unit tests: issuer, audience, subject and lifetime validation of Keycloak access tokens. */
class KeycloakJwtValidationUnitTest {

    private static final String ISS = "https://iam.cbdc.example/realms/cbdc";
    private static final String AUD = "cbdc-wallet-api";
    private final OAuth2TokenValidator<Jwt> validator = KeycloakJwtDecoderFactory.validator(ISS, AUD);

    private static Jwt.Builder token() {
        return Jwt.withTokenValue("t").header("alg", "PS256")
                .issuer(ISS).audience(List.of(AUD)).subject("sub-1")
                .issuedAt(Instant.now().minusSeconds(5)).expiresAt(Instant.now().plusSeconds(290));
    }

    private boolean valid(Jwt jwt) {
        OAuth2TokenValidatorResult r = validator.validate(jwt);
        return !r.hasErrors();
    }

    @Test
    void acceptsWellFormedToken() {
        assertThat(valid(token().build())).isTrue();
    }

    @Test
    void rejectsWrongIssuer() {
        assertThat(valid(token().issuer("https://evil.example/realms/cbdc").build())).isFalse();
    }

    @Test
    void rejectsWrongOrMissingAudience() {
        assertThat(valid(token().audience(List.of("account")).build())).isFalse();
        assertThat(valid(token().claims(c -> c.remove("aud")).build())).isFalse();
    }

    @Test
    void rejectsMissingSubject() {
        assertThat(valid(token().claims(c -> c.remove("sub")).build())).isFalse();
    }

    @Test
    void rejectsExpiredToken() {
        assertThat(valid(token().issuedAt(Instant.now().minusSeconds(900)).expiresAt(Instant.now().minusSeconds(600)).build())).isFalse();
    }

    @Test
    void factoryRequiresIssuerAudienceAndJwksLocation() {
        assertThatThrownBy(() -> KeycloakJwtDecoderFactory.validator(" ", AUD)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> KeycloakJwtDecoderFactory.validator(ISS, null)).isInstanceOf(IllegalArgumentException.class);
        CbdcIamProperties props = new CbdcIamProperties();
        assertThatThrownBy(() -> KeycloakJwtDecoderFactory.create(props, ISS, AUD)).isInstanceOf(IllegalStateException.class);
        props.setIssuerUri(ISS);
        assertThat(props.effectiveJwkSetUri()).isEqualTo(ISS + "/protocol/openid-connect/certs");
        props.setJwkSetUri("https://iam.cbdc.example/certs");
        assertThat(props.effectiveJwkSetUri()).isEqualTo("https://iam.cbdc.example/certs");
        JwtDecoder decoder = KeycloakJwtDecoderFactory.create(props, ISS, AUD);
        assertThat(decoder).isNotNull();
    }

    @Test
    void propertiesHaveRegulatedDefaults() {
        CbdcIamProperties p = new CbdcIamProperties();
        assertThat(p.isEnabled()).isFalse();
        assertThat(p.getResourceClientId()).isEqualTo("cbdc-wallet-api");
        assertThat(p.getStepUpThresholdMinor()).isEqualTo(100_000L);
        assertThat(p.getStepUpAcrValues()).containsExactly("loa2", "loa3");
        assertThat(p.getAllowedAlgorithms()).containsExactly("PS256", "ES256");
        p.setEnabled(true);
        p.setResourceClientId("x");
        p.setStepUpThresholdMinor(5);
        p.setStepUpAcrValues(List.of("loa3"));
        p.setAllowedAlgorithms(List.of("ES256"));
        assertThat(p.isEnabled()).isTrue();
        assertThat(p.getResourceClientId()).isEqualTo("x");
        assertThat(p.getStepUpThresholdMinor()).isEqualTo(5L);
        assertThat(p.getStepUpAcrValues()).containsExactly("loa3");
        assertThat(p.getAllowedAlgorithms()).containsExactly("ES256");
        p.setIssuerUri(null);
        assertThat(p.effectiveJwkSetUri()).isEmpty();
    }
}
