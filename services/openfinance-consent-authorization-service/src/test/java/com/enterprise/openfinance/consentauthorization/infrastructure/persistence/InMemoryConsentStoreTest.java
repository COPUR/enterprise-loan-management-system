package com.enterprise.openfinance.consentauthorization.infrastructure.persistence;

import com.enterprise.openfinance.consentauthorization.domain.command.CreateConsentCommand;
import com.enterprise.openfinance.consentauthorization.domain.model.Consent;
import com.enterprise.openfinance.consentauthorization.domain.model.ConsentRequester;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
class InMemoryConsentStoreTest {

    private static final Instant NOW = Instant.parse("2026-02-09T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    void shouldSaveAndFindConsentById() {
        InMemoryConsentStore store = new InMemoryConsentStore();
        Consent consent = consent("CUST-1", "TPP-1");

        Consent saved = store.save(consent);
        Optional<Consent> found = store.findById(consent.getConsentId());

        assertThat(saved).isSameAs(consent);
        assertThat(found).containsSame(consent);
    }

    @Test
    void shouldReturnEmptyForUnknownConsentId() {
        InMemoryConsentStore store = new InMemoryConsentStore();

        assertThat(store.findById("CONSENT-UNKNOWN")).isEmpty();
        assertThat(store.findByIdForUpdate("CONSENT-UNKNOWN")).isEmpty();
        assertThat(store.findByIdForShare("CONSENT-UNKNOWN")).isEmpty();
    }

    @Test
    void lockingReadFindsTheSameConsent() {
        InMemoryConsentStore store = new InMemoryConsentStore();
        Consent consent = store.save(consent("CUST-4", "TPP-4"));

        assertThat(store.findByIdForUpdate(consent.getConsentId())).containsSame(consent);
        assertThat(store.findByIdForShare(consent.getConsentId())).containsSame(consent);
    }

    @Test
    void shouldFindConsentsByCustomerId() {
        InMemoryConsentStore store = new InMemoryConsentStore();
        Consent first = consent("CUST-2", "TPP-1");
        Consent second = consent("CUST-2", "TPP-2");
        Consent third = consent("CUST-3", "TPP-3");
        store.save(first);
        store.save(second);
        store.save(third);

        List<Consent> customerConsents = store.findByCustomerId("CUST-2");

        assertThat(customerConsents).containsExactlyInAnyOrder(first, second);
        assertThat(customerConsents).doesNotContain(third);
    }

    @Test
    void claimsTheEarliestDuePendingOrAuthorizedConsent() {
        InMemoryConsentStore store = new InMemoryConsentStore();
        Consent later = store.save(consent("CUST-5", "TPP-5", NOW.plusSeconds(20)));
        Consent earliest = store.save(consent("CUST-6", "TPP-6", NOW.plusSeconds(10)));
        earliest.authorize(NOW.plusSeconds(1));
        Consent revoked = consent("CUST-7", "TPP-7", NOW.plusSeconds(5));
        revoked.revoke("Customer request", NOW.plusSeconds(1));
        store.save(revoked);
        Consent alreadyExpired = consent("CUST-8", "TPP-8", NOW.plusSeconds(5));
        alreadyExpired.expireIfDue(NOW.plusSeconds(5));
        store.save(alreadyExpired);
        store.save(consent("CUST-9", "TPP-9", NOW.plusSeconds(3600)));

        assertThat(store.claimNextDueForExpiry(NOW.plusSeconds(9))).as("nothing pending or authorized is due").isEmpty();
        assertThat(store.claimNextDueForExpiry(NOW.plusSeconds(30))).containsSame(earliest);
        earliest.expireIfDue(NOW.plusSeconds(30));
        assertThat(store.claimNextDueForExpiry(NOW.plusSeconds(30))).containsSame(later);
    }

    private static Consent consent(String customerId, String participantId, Instant expiresAt) {
        return Consent.create(
                new CreateConsentCommand(customerId, participantId, Set.of("ReadAccounts"), "PFM", expiresAt),
                new ConsentRequester(null, participantId, false, false),
                CLOCK);
    }

    private static Consent consent(String customerId, String participantId) {
        return Consent.create(
                new CreateConsentCommand(
                        customerId,
                        participantId,
                        Set.of("ReadAccounts"),
                        "PFM",
                        NOW.plusSeconds(3600)
                ),
                new ConsentRequester(null, participantId, false, false),
                CLOCK
        );
    }
}
