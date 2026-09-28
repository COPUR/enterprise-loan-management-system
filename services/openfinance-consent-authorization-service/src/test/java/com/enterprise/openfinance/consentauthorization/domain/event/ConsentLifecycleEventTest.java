package com.enterprise.openfinance.consentauthorization.domain.event;

import com.enterprise.openfinance.consentauthorization.domain.model.Consent;
import com.enterprise.openfinance.consentauthorization.domain.model.ConsentStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConsentLifecycleEventTest {

    private static final Instant CREATED_AT = Instant.parse("2026-02-09T10:00:00Z");
    private static final Instant EXPIRES_AT = Instant.parse("2026-02-09T11:00:00.123456Z");

    @Test
    void expiredEventIdIsIndependentOfObservationTime() {
        Consent observedByPodA = authorizedConsent();
        Consent observedByPodB = authorizedConsent();
        observedByPodA.expireIfDue(EXPIRES_AT.plusSeconds(1));
        observedByPodB.expireIfDue(EXPIRES_AT.plusSeconds(3600));

        ConsentLifecycleEvent first = ConsentLifecycleEvent.expired(observedByPodA);
        ConsentLifecycleEvent second = ConsentLifecycleEvent.expired(observedByPodB);

        assertThat(first.eventId()).isEqualTo(second.eventId());
        assertThat(first.occurredAt()).as("business time of the fact").isEqualTo(EXPIRES_AT);
        assertThat(first.eventType()).isEqualTo(ConsentEventType.EXPIRED);
        assertThat(first.status()).isEqualTo(ConsentStatus.EXPIRED);
        assertThat(first.eventId())
                .isEqualTo(ConsentLifecycleEvent.from(observedByPodA, ConsentEventType.EXPIRED, EXPIRES_AT).eventId());
    }

    @Test
    void expiredFactRequiresAnExpiredConsent() {
        assertThatThrownBy(() -> ConsentLifecycleEvent.expired(authorizedConsent()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("expired");
    }

    private static Consent authorizedConsent() {
        return Consent.restore(
                "CONSENT-EXPIRY-1",
                "CUST-1",
                "TPP-1",
                Set.of("READACCOUNTS"),
                "PFM",
                CREATED_AT,
                EXPIRES_AT,
                ConsentStatus.AUTHORIZED,
                CREATED_AT.plusSeconds(60),
                null,
                null);
    }
}
