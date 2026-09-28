package com.enterprise.openfinance.consentauthorization.jwtlifecycle.domain.model;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("unit")
class InternalTokenIssueResultTest {

    private static final Instant ISSUED_AT = Instant.parse("2026-02-11T10:00:00Z");
    private static final Instant EXPIRES_AT = ISSUED_AT.plusSeconds(900);

    @Test
    void acceptsAValidIssuedToken() {
        assertThatCode(() -> new InternalTokenIssueResult("token", "Bearer", 900, "jti-1", ISSUED_AT, EXPIRES_AT))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsEachMissingOrInvalidValue() {
        for (String missing : new String[] {null, " "}) {
            assertThatThrownBy(() -> result(missing, "Bearer", "jti-1")).hasMessage("accessToken is required");
            assertThatThrownBy(() -> result("token", missing, "jti-1")).hasMessage("tokenType is required");
            assertThatThrownBy(() -> result("token", "Bearer", missing)).hasMessage("jti is required");
        }
        assertThatThrownBy(() -> new InternalTokenIssueResult("token", "Bearer", 0, "jti-1", ISSUED_AT, EXPIRES_AT))
                .hasMessage("expiresInSeconds must be greater than zero");
        assertThatThrownBy(() -> new InternalTokenIssueResult("token", "Bearer", 900, "jti-1", null, EXPIRES_AT))
                .hasMessage("issuedAt and expiresAt are required");
        assertThatThrownBy(() -> new InternalTokenIssueResult("token", "Bearer", 900, "jti-1", ISSUED_AT, null))
                .hasMessage("issuedAt and expiresAt are required");
        assertThatThrownBy(() -> new InternalTokenIssueResult("token", "Bearer", 900, "jti-1", ISSUED_AT, ISSUED_AT))
                .hasMessage("expiresAt must be after issuedAt");
    }

    private static InternalTokenIssueResult result(String accessToken, String tokenType, String jti) {
        return new InternalTokenIssueResult(accessToken, tokenType, 900, jti, ISSUED_AT, EXPIRES_AT);
    }
}
