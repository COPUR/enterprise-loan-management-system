package com.enterprise.openfinance.consentauthorization.jwtlifecycle.infrastructure.config;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class InternalSecurityPropertiesTest {

    private static ValidatorFactory validatorFactory;
    private static Validator validator;

    @BeforeAll
    static void createValidator() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        validator = validatorFactory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        validatorFactory.close();
    }

    @Test
    void shouldExposeConfiguredValuesThroughAccessors() {
        InternalSecurityProperties properties = new InternalSecurityProperties();
        properties.setIssuer("issuer");
        properties.setAudience("audience");
        properties.setJwtHmacSecret("0123456789abcdef0123456789abcdef");
        properties.setAccessTokenTtl(Duration.ofMinutes(5));
        properties.setAllowedClockSkew(Duration.ofSeconds(20));
        properties.setInternalUsername("runtime-user");
        properties.setInternalPassword("runtime-password");
        properties.setMaxFailedAttempts(7);
        properties.setFailedAttemptWindow(Duration.ofMinutes(10));
        properties.setLockDuration(Duration.ofMinutes(3));

        assertThat(properties.getIssuer()).isEqualTo("issuer");
        assertThat(properties.getAudience()).isEqualTo("audience");
        assertThat(properties.getJwtHmacSecret()).isEqualTo("0123456789abcdef0123456789abcdef");
        assertThat(properties.getAccessTokenTtl()).isEqualTo(Duration.ofMinutes(5));
        assertThat(properties.getAllowedClockSkew()).isEqualTo(Duration.ofSeconds(20));
        assertThat(properties.getInternalUsername()).isEqualTo("runtime-user");
        assertThat(properties.getInternalPassword()).isEqualTo("runtime-password");
        assertThat(properties.getMaxFailedAttempts()).isEqualTo(7);
        assertThat(properties.getFailedAttemptWindow()).isEqualTo(Duration.ofMinutes(10));
        assertThat(properties.getLockDuration()).isEqualTo(Duration.ofMinutes(3));
    }

    @Test
    void hasNoBuiltInSecretDefaults() {
        InternalSecurityProperties properties = new InternalSecurityProperties();

        assertThat(properties.getJwtHmacSecret()).isNull();
        assertThat(properties.getInternalUsername()).isNull();
        assertThat(properties.getInternalPassword()).isNull();
        assertThat(violatedFields(properties))
                .contains("jwtHmacSecret", "internalUsername", "internalPassword");
    }

    /**
     * Secret-bearing fields carry no content constraint: Spring Boot's bind-validation failure report prints the
     * rejected value, so markers, placeholders, whitespace and control characters are refused by
     * {@code SecurityConfigurationGuard}, which names keys only (outbox HLD section 18.3).
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "RUNTIME_MANAGED__USE_SYSTEM_SECRETS_API",
            "${OPENFINANCE_INTERNAL_JWT_HMAC_SECRET}",
            "prefix-${OPENFINANCE_INTERNAL_PASSWORD}",
            "externally-supplied-signing-material-0123456789\n",
            " externally-supplied-password"
    })
    void secretFieldsHaveNoContentConstraintThatWouldEchoTheValue(String refusedByTheGuard) {
        InternalSecurityProperties properties = validProperties();
        properties.setJwtHmacSecret(refusedByTheGuard);
        properties.setInternalUsername(refusedByTheGuard);
        properties.setInternalPassword(refusedByTheGuard);

        assertThat(violatedFields(properties)).isEmpty();
    }

    @Test
    void blankSecretsAreStillRejectedAtBindTime() {
        InternalSecurityProperties properties = validProperties();
        properties.setJwtHmacSecret(" ");
        properties.setInternalUsername("");
        properties.setInternalPassword("\t");

        assertThat(violatedFields(properties))
                .containsExactlyInAnyOrder("jwtHmacSecret", "internalUsername", "internalPassword");
    }

    @Test
    void acceptsExternallySuppliedValues() {
        assertThat(violatedFields(validProperties())).isEmpty();
    }

    private static InternalSecurityProperties validProperties() {
        InternalSecurityProperties properties = new InternalSecurityProperties();
        properties.setJwtHmacSecret("externally-supplied-signing-material-0123456789");
        properties.setInternalUsername("svc-consent-internal");
        properties.setInternalPassword("externally-supplied-password");
        return properties;
    }

    private static Set<String> violatedFields(InternalSecurityProperties properties) {
        Set<ConstraintViolation<InternalSecurityProperties>> violations = validator.validate(properties);
        return violations.stream()
                .map(violation -> violation.getPropertyPath().toString())
                .collect(java.util.stream.Collectors.toSet());
    }
}
