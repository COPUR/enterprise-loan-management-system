package com.bank.loan.infrastructure.external;

import com.bank.loan.application.BureauCreditPort;
import com.bank.loan.domain.BureauProvider;
import com.bank.loan.domain.BureauRiskTier;
import com.bank.shared.kernel.domain.CustomerId;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DryRunBureauAdaptersTest {

    @Test
    void consentAdapterShouldGrantValidDryRunConsentAndFailClosedWhenDisabledOrRevoked() {
        DryRunBureauConsentAdapter adapter = new DryRunBureauConsentAdapter(true);
        CustomerId customerId = CustomerId.of("CUST-DRYRUN-01");

        assertThat(adapter.hasActiveConsent(customerId, "CONSENT-KKB-01")).isTrue();
        assertThat(adapter.hasActiveConsent(customerId, "REVOKED-01")).isFalse();
        assertThat(adapter.hasActiveConsent(customerId, "denied-02")).isFalse();
        assertThat(adapter.hasActiveConsent(customerId, "  ")).isFalse();
        assertThat(adapter.hasActiveConsent(null, "CONSENT-KKB-01")).isFalse();

        DryRunBureauConsentAdapter disabled = new DryRunBureauConsentAdapter(false);
        assertThat(disabled.hasActiveConsent(customerId, "CONSENT-KKB-01")).isFalse();
    }

    @Test
    void creditAdapterShouldReturnDeterministicBoundedScoreAndFailClosedWhenDisabled() {
        Instant fixedNow = Instant.parse("2026-12-17T07:05:00Z");
        DryRunBureauCreditAdapter adapter =
            new DryRunBureauCreditAdapter(true, Clock.fixed(fixedNow, ZoneOffset.UTC));
        CustomerId customerId = CustomerId.of("CUST-DRYRUN-02");

        BureauCreditPort.BureauPullResult first =
            adapter.fetchScore(customerId, BureauProvider.FINDEKS, "CONSENT-001");
        BureauCreditPort.BureauPullResult replay =
            adapter.fetchScore(customerId, BureauProvider.FINDEKS, "CONSENT-001");

        assertThat(first).isEqualTo(replay);
        assertThat(first.provider()).isEqualTo(BureauProvider.FINDEKS);
        assertThat(first.score()).isBetween(BureauRiskTier.MIN_SCORE, BureauRiskTier.MAX_SCORE);
        assertThat(first.scoredAt()).isEqualTo(fixedNow);

        assertThatThrownBy(() -> adapter.fetchScore(customerId, BureauProvider.KKB, "  "))
            .isInstanceOf(IllegalArgumentException.class);

        DryRunBureauCreditAdapter disabled = new DryRunBureauCreditAdapter(false);
        assertThatThrownBy(() -> disabled.fetchScore(customerId, BureauProvider.KKB, "CONSENT-001"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("dry-run");
    }
}
