package com.enterprise.openfinance.consentauthorization.domain.model;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("unit")
class AuthorizationCodeGrantTest {

    private static final Instant ISSUED_AT = Instant.parse("2026-02-11T10:00:00Z");
    private static final Instant EXPIRES_AT = Instant.parse("2026-02-11T10:05:00Z");

    @Test
    void shouldConsumeCodeOnlyOnce() {
        AuthorizationCodeGrant grant = sampleGrant();

        grant.consume(ISSUED_AT.plusSeconds(10));

        assertThat(grant.isConsumed()).isTrue();
        assertThat(grant.getConsumedAt()).isEqualTo(ISSUED_AT.plusSeconds(10));

        assertThatThrownBy(() -> grant.consume(ISSUED_AT.plusSeconds(20)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already consumed");
    }

    @Test
    void shouldTreatCodeAsExpiredAtTtlBoundary() {
        AuthorizationCodeGrant grant = sampleGrant();

        assertThat(grant.isExpired(EXPIRES_AT.minusMillis(1))).isFalse();
        assertThat(grant.isExpired(EXPIRES_AT)).isTrue();
    }

    @Test
    void shouldMatchClientAndRedirect() {
        AuthorizationCodeGrant grant = sampleGrant();

        assertThat(grant.matchesClientAndRedirect("client-app", "https://tpp.example/callback")).isTrue();
        assertThat(grant.matchesClientAndRedirect("other-client", "https://tpp.example/callback")).isFalse();
    }

    private static AuthorizationCodeGrant sampleGrant() {
        return new AuthorizationCodeGrant(
                "AUTH_CODE_1",
                "client-app",
                "https://tpp.example/callback",
                "ReadAccounts ReadBalances",
                "CONSENT-1",
                "challenge",
                "S256",
                ISSUED_AT,
                EXPIRES_AT
        );
    }

    @Test
    void rejectsEachMissingOrBlankValue() {
        for (String missing : new String[] {null, " "}) {
            assertRejected(() -> grant(missing, "client-app", "https://tpp.example/callback", "ReadAccounts",
                    "CONSENT-1", "challenge", "S256", ISSUED_AT, EXPIRES_AT), "code is required");
            assertRejected(() -> grant("AUTH_CODE_1", missing, "https://tpp.example/callback", "ReadAccounts",
                    "CONSENT-1", "challenge", "S256", ISSUED_AT, EXPIRES_AT), "clientId is required");
            assertRejected(() -> grant("AUTH_CODE_1", "client-app", missing, "ReadAccounts",
                    "CONSENT-1", "challenge", "S256", ISSUED_AT, EXPIRES_AT), "redirectUri is required");
            assertRejected(() -> grant("AUTH_CODE_1", "client-app", "https://tpp.example/callback", missing,
                    "CONSENT-1", "challenge", "S256", ISSUED_AT, EXPIRES_AT), "scope is required");
            assertRejected(() -> grant("AUTH_CODE_1", "client-app", "https://tpp.example/callback", "ReadAccounts",
                    missing, "challenge", "S256", ISSUED_AT, EXPIRES_AT), "consentId is required");
            assertRejected(() -> grant("AUTH_CODE_1", "client-app", "https://tpp.example/callback", "ReadAccounts",
                    "CONSENT-1", missing, "S256", ISSUED_AT, EXPIRES_AT), "codeChallenge is required");
            assertRejected(() -> grant("AUTH_CODE_1", "client-app", "https://tpp.example/callback", "ReadAccounts",
                    "CONSENT-1", "challenge", missing, ISSUED_AT, EXPIRES_AT), "codeChallengeMethod is required");
        }
        assertRejected(() -> grant("AUTH_CODE_1", "client-app", "https://tpp.example/callback", "ReadAccounts",
                "CONSENT-1", "challenge", "S256", null, EXPIRES_AT), "issuedAt is required");
        for (Instant invalidExpiry : new Instant[] {null, ISSUED_AT}) {
            assertRejected(() -> grant("AUTH_CODE_1", "client-app", "https://tpp.example/callback", "ReadAccounts",
                    "CONSENT-1", "challenge", "S256", ISSUED_AT, invalidExpiry), "expiresAt must be after issuedAt");
        }
    }

    @Test
    void restoreRequiresConsumedAtForAConsumedCode() {
        assertThatThrownBy(() -> AuthorizationCodeGrant.restore("AUTH_CODE_1", "client-app",
                "https://tpp.example/callback", "ReadAccounts", "CONSENT-1", "challenge", "S256",
                ISSUED_AT, EXPIRES_AT, true, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("consumedAt is required for a consumed code");

        AuthorizationCodeGrant consumed = AuthorizationCodeGrant.restore("AUTH_CODE_1", "client-app",
                "https://tpp.example/callback", "ReadAccounts", "CONSENT-1", "challenge", "S256",
                ISSUED_AT, EXPIRES_AT, true, ISSUED_AT.plusSeconds(1));
        assertThat(consumed.isConsumed()).isTrue();
        assertThat(consumed.getConsumedAt()).isEqualTo(ISSUED_AT.plusSeconds(1));
    }

    @Test
    void refusesToConsumeAnExpiredCode() {
        AuthorizationCodeGrant grant = sampleGrant();

        assertThatThrownBy(() -> grant.consume(EXPIRES_AT))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("authorization code expired");
        assertThat(grant.isConsumed()).isFalse();
    }

    @Test
    void matchRequiresTheRegisteredRedirectToo() {
        assertThat(sampleGrant().matchesClientAndRedirect("client-app", "https://tpp.example/other")).isFalse();
    }

    private static AuthorizationCodeGrant grant(String code, String clientId, String redirectUri, String scope,
                                                String consentId, String codeChallenge, String method,
                                                Instant issuedAt, Instant expiresAt) {
        return new AuthorizationCodeGrant(
                code, clientId, redirectUri, scope, consentId, codeChallenge, method, issuedAt, expiresAt);
    }

    private static void assertRejected(org.assertj.core.api.ThrowableAssert.ThrowingCallable creation, String message) {
        assertThatThrownBy(creation)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(message);
    }
}

