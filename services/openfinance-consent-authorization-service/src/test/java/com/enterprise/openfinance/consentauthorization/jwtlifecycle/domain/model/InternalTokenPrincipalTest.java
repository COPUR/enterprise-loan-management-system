package com.enterprise.openfinance.consentauthorization.jwtlifecycle.domain.model;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("unit")
class InternalTokenPrincipalTest {

    private static final Instant ISSUED_AT = Instant.parse("2026-02-11T10:00:00Z");
    private static final Instant EXPIRES_AT = ISSUED_AT.plusSeconds(900);

    @Test
    void acceptsAValidPrincipal() {
        assertThatCode(() -> new InternalTokenPrincipal("service-account", "jti-1", ISSUED_AT, EXPIRES_AT))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsEachMissingOrInvalidValue() {
        for (String missing : new String[] {null, " "}) {
            assertThatThrownBy(() -> new InternalTokenPrincipal(missing, "jti-1", ISSUED_AT, EXPIRES_AT))
                    .hasMessage("subject is required");
            assertThatThrownBy(() -> new InternalTokenPrincipal("service-account", missing, ISSUED_AT, EXPIRES_AT))
                    .hasMessage("jti is required");
        }
        assertThatThrownBy(() -> new InternalTokenPrincipal("service-account", "jti-1", null, EXPIRES_AT))
                .hasMessage("issuedAt and expiresAt are required");
        assertThatThrownBy(() -> new InternalTokenPrincipal("service-account", "jti-1", ISSUED_AT, null))
                .hasMessage("issuedAt and expiresAt are required");
        assertThatThrownBy(() -> new InternalTokenPrincipal("service-account", "jti-1", ISSUED_AT, ISSUED_AT))
                .hasMessage("expiresAt must be after issuedAt");
    }
}
