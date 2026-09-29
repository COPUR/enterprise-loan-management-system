package com.enterprise.openfinance.consentauthorization.application;

import com.enterprise.openfinance.consentauthorization.domain.command.CreateConsentCommand;
import com.enterprise.openfinance.consentauthorization.domain.event.ConsentEventType;
import com.enterprise.openfinance.consentauthorization.domain.event.ConsentLifecycleEvent;
import com.enterprise.openfinance.consentauthorization.domain.model.Consent;
import com.enterprise.openfinance.consentauthorization.domain.model.ConsentRequester;
import com.enterprise.openfinance.consentauthorization.domain.model.ConsentStatus;
import com.enterprise.openfinance.consentauthorization.infrastructure.persistence.InMemoryConsentStore;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Classical tests: the real in-memory consent adapter and a recording event port.
 */
@Tag("unit")
class ConsentExpiryServiceTest {

    private static final Instant NOW = Instant.parse("2026-02-09T10:00:00Z");
    private static final ConsentRequester TPP = new ConsentRequester(null, "TPP-01", false, false);

    private final InMemoryConsentStore store = new InMemoryConsentStore();
    private final List<ConsentLifecycleEvent> events = new ArrayList<>();

    @Test
    void expiresDueConsentAndPublishesDeterministicFact() {
        Consent consent = store.save(authorized("CUST-EXP-1", NOW.plusSeconds(30)));

        boolean expired = service(NOW.plusSeconds(95)).expireNextDueConsent();

        assertThat(expired).isTrue();
        Consent stored = store.findById(consent.getConsentId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(ConsentStatus.EXPIRED);
        assertThat(events).singleElement().satisfies(event -> {
            assertThat(event.eventType()).isEqualTo(ConsentEventType.EXPIRED);
            assertThat(event.eventId()).isEqualTo(ConsentLifecycleEvent.expired(stored).eventId());
            assertThat(event.occurredAt()).as("business time (expiry), not sweep time").isEqualTo(NOW.plusSeconds(30));
            assertThat(event.status()).isEqualTo(ConsentStatus.EXPIRED);
        });
    }

    @Test
    void secondRunIsNoOp() {
        Consent pending = store.save(Consent.create(command("CUST-EXP-2", NOW.plusSeconds(30)), TPP, fixed(NOW)));
        ConsentExpiryService service = service(NOW.plusSeconds(31));

        assertThat(service.expireNextDueConsent()).as("a pending consent expires too").isTrue();
        assertThat(service.expireNextDueConsent()).isFalse();

        assertThat(store.findById(pending.getConsentId()).orElseThrow().getStatus()).isEqualTo(ConsentStatus.EXPIRED);
        assertThat(events).hasSize(1);
    }

    @Test
    void revokedAndFutureConsentsAreIgnored() {
        Consent revoked = authorized("CUST-EXP-3", NOW.plusSeconds(30));
        revoked.revoke("Customer request", NOW.plusSeconds(2));
        store.save(revoked);
        Consent future = store.save(authorized("CUST-EXP-4", NOW.plusSeconds(3600)));

        assertThat(service(NOW.plusSeconds(60)).expireNextDueConsent()).isFalse();

        assertThat(store.findById(revoked.getConsentId()).orElseThrow().getStatus()).isEqualTo(ConsentStatus.REVOKED);
        assertThat(store.findById(future.getConsentId()).orElseThrow().getStatus()).isEqualTo(ConsentStatus.AUTHORIZED);
        assertThat(events).isEmpty();
    }

    private ConsentExpiryService service(Instant at) {
        return new ConsentExpiryService(store, events::add, fixed(at));
    }

    private static Consent authorized(String customerId, Instant expiresAt) {
        Consent consent = Consent.create(command(customerId, expiresAt), TPP, fixed(NOW));
        consent.authorize(NOW.plusSeconds(1));
        return consent;
    }

    private static CreateConsentCommand command(String customerId, Instant expiresAt) {
        return new CreateConsentCommand(customerId, "TPP-01", Set.of("ReadAccounts"), "PFM", expiresAt);
    }

    private static Clock fixed(Instant at) {
        return Clock.fixed(at, ZoneOffset.UTC);
    }
}
