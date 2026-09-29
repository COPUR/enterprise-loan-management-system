package com.enterprise.openfinance.consentauthorization.domain.model;

import com.enterprise.openfinance.consentauthorization.domain.command.CreateConsentCommand;
import com.enterprise.openfinance.consentauthorization.domain.exception.ConsentAccessDeniedException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConsentTest {

    private static final Instant NOW = Instant.parse("2026-02-09T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final ConsentRequester TPP = new ConsentRequester(null, "TPP-9001", false, false);
    private static final ConsentRequester OWNING_PSU_WITH_SCA = new ConsentRequester("CUST-9001", "portal", true, true);

    @Test
    void createRejectsParticipantMismatch() {
        ConsentRequester otherTpp = new ConsentRequester(null, "TPP-OTHER", false, false);

        assertThatThrownBy(() -> Consent.create(command(Set.of("ReadAccounts"), NOW.plusSeconds(3600)), otherTpp, CLOCK))
                .isInstanceOf(ConsentAccessDeniedException.class)
                .isNotInstanceOf(IllegalStateException.class)
                .hasMessage("Access to the consent is not permitted");
        assertThatThrownBy(() -> Consent.create(command(Set.of("ReadAccounts"), NOW.plusSeconds(3600)),
                OWNING_PSU_WITH_SCA, CLOCK))
                .isInstanceOf(ConsentAccessDeniedException.class);
        assertThatThrownBy(() -> Consent.create(command(Set.of("ReadAccounts"), NOW.plusSeconds(3600)), null, CLOCK))
                .isInstanceOf(ConsentAccessDeniedException.class);
    }

    @Test
    void isVisibleToOwningParticipantOrFirstPartyCustomerOnly() {
        Consent consent = Consent.create(command(Set.of("ReadAccounts"), NOW.plusSeconds(3600)), TPP, CLOCK);

        assertThat(consent.isVisibleTo(TPP)).isTrue();
        assertThat(consent.isVisibleTo(new ConsentRequester("CUST-9001", "portal", true, false))).isTrue();
        assertThat(consent.isVisibleTo(new ConsentRequester("CUST-9001", "TPP-OTHER", false, false)))
                .as("a TPP acting for the same customer but another participant")
                .isFalse();
        assertThat(consent.isVisibleTo(new ConsentRequester("CUST-OTHER", "portal", true, true))).isFalse();
        assertThat(consent.isVisibleTo(new ConsentRequester(null, null, true, true))).isFalse();
        assertThat(consent.isVisibleTo(null)).isFalse();
        assertThat(consent.canBeRevokedBy(TPP)).isTrue();
        assertThat(consent.canBeRevokedBy(new ConsentRequester("CUST-9001", "portal", true, false))).isTrue();
        assertThat(consent.canBeRevokedBy(new ConsentRequester(null, "TPP-OTHER", false, false))).isFalse();
    }

    @Test
    void canBeAuthorizedOnlyByFirstPartyOwningCustomerWithSca() {
        Consent consent = Consent.create(command(Set.of("ReadAccounts"), NOW.plusSeconds(3600)), TPP, CLOCK);

        assertThat(consent.canBeAuthorizedBy(OWNING_PSU_WITH_SCA)).isTrue();
        assertThat(consent.canBeAuthorizedBy(TPP)).as("the TPP itself").isFalse();
        assertThat(consent.canBeAuthorizedBy(new ConsentRequester("CUST-9001", "TPP-9001", false, true)))
                .as("the TPP presenting the customer's subject").isFalse();
        assertThat(consent.canBeAuthorizedBy(new ConsentRequester("CUST-9001", "portal", true, false)))
                .as("first-party without SCA").isFalse();
        assertThat(consent.canBeAuthorizedBy(new ConsentRequester("CUST-OTHER", "portal", true, true)))
                .as("another customer").isFalse();
        assertThat(consent.canBeAuthorizedBy(null)).isFalse();
    }

    @Test
    void shouldCreatePendingConsentWithNormalizedScopes() {
        Consent consent = Consent.create(command(Set.of("ReadAccounts", " read_balances ", "READ-TRANSACTIONS"), NOW.plusSeconds(1200)), TPP, CLOCK);

        assertThat(consent.getConsentId()).startsWith("CONSENT-");
        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.PENDING);
        assertThat(consent.getScopes()).containsExactlyInAnyOrder("READACCOUNTS", "READBALANCES", "READTRANSACTIONS");
        assertThat(consent.getCreatedAt()).isEqualTo(NOW);
    }

    @Test
    void shouldRejectCreateWhenExpiryIsNotInFuture() {
        assertThatThrownBy(() -> Consent.create(command(Set.of("ReadAccounts"), NOW), TPP, CLOCK))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("expiresAt must be in the future");
    }

    @Test
    void shouldRejectUnsupportedScopeOnCreate() {
        assertThatThrownBy(() -> Consent.create(command(Set.of("ReadAdminData"), NOW.plusSeconds(3600)), TPP, CLOCK))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("invalid scope");
    }

    @Test
    void shouldRejectScopeThatIsBlankOnceCanonical() {
        // A blank entry never reaches the aggregate (CreateConsentCommand rejects it); separators alone do.
        assertThatThrownBy(() -> Consent.create(command(Set.of("_-_"), NOW.plusSeconds(3600)), TPP, CLOCK))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("scope cannot be blank");
    }

    @Test
    void shouldAuthorizeConsentAndRemainIdempotent() {
        Consent consent = Consent.create(command(Set.of("ReadAccounts"), NOW.plusSeconds(3600)), TPP, CLOCK);

        Instant firstAuth = NOW.plusSeconds(30);
        consent.authorize(firstAuth);
        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.AUTHORIZED);
        assertThat(consent.getAuthorizedAt()).isEqualTo(firstAuth);

        consent.authorize(NOW.plusSeconds(60));
        assertThat(consent.getAuthorizedAt()).isEqualTo(firstAuth);
    }

    @Test
    void shouldNotAuthorizeRevokedConsent() {
        Consent consent = Consent.create(command(Set.of("ReadAccounts"), NOW.plusSeconds(3600)), TPP, CLOCK);
        consent.revoke("Customer request", NOW.plusSeconds(10));

        assertThatThrownBy(() -> consent.authorize(NOW.plusSeconds(20)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("revoked");
        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.REVOKED);
    }

    @Test
    void shouldMarkConsentExpiredWhenAuthorizationAfterExpiry() {
        Consent consent = Consent.create(command(Set.of("ReadAccounts"), NOW.plusSeconds(10)), TPP, CLOCK);

        assertThatThrownBy(() -> consent.authorize(NOW.plusSeconds(11)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("expired");
        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.EXPIRED);
    }

    @Test
    void shouldRequireRevocationReason() {
        Consent consent = Consent.create(command(Set.of("ReadAccounts"), NOW.plusSeconds(3600)), TPP, CLOCK);

        assertThatThrownBy(() -> consent.revoke(" ", NOW.plusSeconds(30)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("revocation reason is required");
    }

    @Test
    void revokeRejectsReasonLongerThan500() {
        Consent consent = Consent.create(command(Set.of("ReadAccounts"), NOW.plusSeconds(3600)), TPP, CLOCK);

        assertThatThrownBy(() -> consent.revoke("r".repeat(501), NOW.plusSeconds(30)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("revocation reason must be at most 500 characters");
        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.PENDING);

        consent.revoke("  " + "r".repeat(500) + "  ", NOW.plusSeconds(30));
        assertThat(consent.getRevocationReason()).hasSize(500);
    }

    @Test
    void shouldKeepInitialRevocationDataWhenRevokedTwice() {
        Consent consent = Consent.create(command(Set.of("ReadAccounts"), NOW.plusSeconds(3600)), TPP, CLOCK);
        Instant firstRevokeAt = NOW.plusSeconds(30);

        consent.revoke("Initial reason", firstRevokeAt);
        consent.revoke("Another reason", NOW.plusSeconds(60));

        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.REVOKED);
        assertThat(consent.getRevokedAt()).isEqualTo(firstRevokeAt);
        assertThat(consent.getRevocationReason()).isEqualTo("Initial reason");
    }

    @Test
    void shouldReturnActiveForAuthorizedAndNotExpiredConsent() {
        Consent consent = Consent.create(command(Set.of("ReadAccounts"), NOW.plusSeconds(3600)), TPP, CLOCK);
        consent.authorize(NOW.plusSeconds(10));

        assertThat(consent.isActiveAt(NOW.plusSeconds(20))).isTrue();
        assertThat(consent.statusAt(NOW.plusSeconds(20))).isEqualTo(ConsentStatus.AUTHORIZED);
    }

    @Test
    void statusAtIsPureAndDerivesExpired() {
        Consent authorized = Consent.create(command(Set.of("ReadAccounts"), NOW.plusSeconds(10)), TPP, CLOCK);
        authorized.authorize(NOW.plusSeconds(5));
        Consent pending = Consent.create(command(Set.of("ReadAccounts"), NOW.plusSeconds(10)), TPP, CLOCK);

        assertThat(authorized.statusAt(NOW.plusSeconds(10))).isEqualTo(ConsentStatus.EXPIRED);
        assertThat(authorized.isActiveAt(NOW.plusSeconds(10))).isFalse();
        assertThat(authorized.getStatus()).as("reading never mutates the aggregate").isEqualTo(ConsentStatus.AUTHORIZED);
        assertThat(pending.statusAt(NOW.plusSeconds(11))).isEqualTo(ConsentStatus.EXPIRED);
        assertThat(pending.isActiveAt(NOW.plusSeconds(1))).isFalse();
        assertThat(pending.getStatus()).isEqualTo(ConsentStatus.PENDING);
    }

    @Test
    void expireIfDueTransitionsOnlyOnce() {
        Consent consent = Consent.create(command(Set.of("ReadAccounts"), NOW.plusSeconds(10)), TPP, CLOCK);
        consent.authorize(NOW.plusSeconds(5));

        assertThat(consent.expireIfDue(NOW.plusSeconds(9))).as("not yet due").isFalse();
        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.AUTHORIZED);
        assertThat(consent.expireIfDue(NOW.plusSeconds(10))).isTrue();
        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.EXPIRED);
        assertThat(consent.expireIfDue(NOW.plusSeconds(20))).as("already expired").isFalse();
        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.EXPIRED);
    }

    @Test
    void revokedNeverBecomesExpired() {
        Consent consent = Consent.create(command(Set.of("ReadAccounts"), NOW.plusSeconds(10)), TPP, CLOCK);
        consent.revoke("Customer request", NOW.plusSeconds(5));

        assertThat(consent.statusAt(NOW.plusSeconds(11))).isEqualTo(ConsentStatus.REVOKED);
        assertThat(consent.isActiveAt(NOW.plusSeconds(11))).isFalse();
        assertThat(consent.expireIfDue(NOW.plusSeconds(11))).isFalse();
        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.REVOKED);
    }

    @Test
    void authorizeRejectsConsentAlreadyStoredAsExpired() {
        Consent consent = Consent.create(command(Set.of("ReadAccounts"), NOW.plusSeconds(10)), TPP, CLOCK);
        consent.expireIfDue(NOW.plusSeconds(10));

        assertThatThrownBy(() -> consent.authorize(NOW.plusSeconds(10)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("expired");
        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.EXPIRED);
        assertThat(consent.getAuthorizedAt()).isNull();
    }

    @Test
    void storedExpiredConsentReadsAsExpired() {
        Consent consent = Consent.create(command(Set.of("ReadAccounts"), NOW.plusSeconds(10)), TPP, CLOCK);
        consent.expireIfDue(NOW.plusSeconds(10));

        assertThat(consent.statusAt(NOW.plusSeconds(10))).isEqualTo(ConsentStatus.EXPIRED);
        assertThat(consent.isActiveAt(NOW.plusSeconds(10))).isFalse();
    }

    @Test
    void createTruncatesExpiryToMicros() {
        Instant expiresAtWithNanos = NOW.plusSeconds(3600).plusNanos(123_456_789);

        Consent consent = Consent.create(command(Set.of("ReadAccounts"), expiresAtWithNanos), TPP, CLOCK);

        assertThat(consent.getExpiresAt())
                .as("PostgreSQL timestamptz keeps microseconds; the EXPIRED event id is derived from this value")
                .isEqualTo(NOW.plusSeconds(3600).plusNanos(123_456_000));
    }

    @Test
    void shouldEvaluateScopeCoverageWithNormalization() {
        Consent consent = Consent.create(command(Set.of("ReadAccounts", "ReadBalances"), NOW.plusSeconds(3600)), TPP, CLOCK);

        assertThat(consent.coversScopes(null)).isTrue();
        assertThat(consent.coversScopes(Set.of())).isTrue();
        assertThat(consent.coversScopes(Set.of("read_accounts"))).isTrue();
        assertThat(consent.coversScopes(Set.of("read-accounts", "READ_BALANCES"))).isTrue();
        assertThat(consent.coversScopes(Set.of("read_transactions"))).isFalse();
    }

    @Test
    void permitsAuthorizationCodeOnlyForActiveConsentOfSameParticipantCoveringScopes() {
        Consent consent = Consent.create(
                command(Set.of("ReadAccounts", "ReadBalances"), NOW.plusSeconds(60)), TPP, CLOCK);

        assertThat(consent.permitsAuthorizationCodeFor("TPP-9001", Set.of("read_accounts"), NOW.plusSeconds(1)))
                .as("pending")
                .isFalse();

        consent.authorize(NOW.plusSeconds(1));
        assertThat(consent.permitsAuthorizationCodeFor("TPP-9001", Set.of("read_accounts"), NOW.plusSeconds(2)))
                .isTrue();
        assertThat(consent.permitsAuthorizationCodeFor("TPP-OTHER", Set.of("read_accounts"), NOW.plusSeconds(2)))
                .as("another participant")
                .isFalse();
        assertThat(consent.permitsAuthorizationCodeFor(null, Set.of("read_accounts"), NOW.plusSeconds(2))).isFalse();
        assertThat(consent.permitsAuthorizationCodeFor("TPP-9001", Set.of("read_transactions"), NOW.plusSeconds(2)))
                .as("scope not granted")
                .isFalse();
        assertThat(consent.permitsAuthorizationCodeFor("TPP-9001", Set.of("read_accounts"), NOW.plusSeconds(60)))
                .as("past expiry, before EXPIRED is stored")
                .isFalse();
        assertThat(consent.getStatus()).isEqualTo(ConsentStatus.AUTHORIZED);

        consent.revoke("Customer request", NOW.plusSeconds(3));
        assertThat(consent.permitsAuthorizationCodeFor("TPP-9001", Set.of("read_accounts"), NOW.plusSeconds(4)))
                .as("revoked")
                .isFalse();
    }

    private static CreateConsentCommand command(Set<String> scopes, Instant expiresAt) {
        return new CreateConsentCommand("CUST-9001", "TPP-9001", scopes, "PFM", expiresAt);
    }
}
