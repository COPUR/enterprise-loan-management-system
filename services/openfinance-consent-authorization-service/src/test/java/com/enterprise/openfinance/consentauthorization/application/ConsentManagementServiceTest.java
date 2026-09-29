package com.enterprise.openfinance.consentauthorization.application;

import com.enterprise.openfinance.consentauthorization.domain.command.CreateConsentCommand;
import com.enterprise.openfinance.consentauthorization.domain.event.ConsentEventType;
import com.enterprise.openfinance.consentauthorization.domain.event.ConsentLifecycleEvent;
import com.enterprise.openfinance.consentauthorization.domain.exception.ConsentAccessDeniedException;
import com.enterprise.openfinance.consentauthorization.domain.model.Consent;
import com.enterprise.openfinance.consentauthorization.domain.model.ConsentRequester;
import com.enterprise.openfinance.consentauthorization.domain.model.ConsentStatus;
import com.enterprise.openfinance.consentauthorization.domain.port.out.ConsentEventPort;
import com.enterprise.openfinance.consentauthorization.domain.port.out.ConsentStore;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConsentManagementServiceTest {

    private static final Instant NOW = Instant.parse("2026-02-09T10:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final ConsentEventPort NO_OP_EVENTS = event -> { };

    @Test
    void shouldCreateAuthorizeAndRevokeConsent() {
        ConsentStore store = new InMemoryStore();
        ConsentManagementService service = new ConsentManagementService(store, NO_OP_EVENTS, FIXED_CLOCK);

        CreateConsentCommand command = new CreateConsentCommand(
                "CUST-1001",
                "TPP-01",
                java.util.Set.of("read_accounts", "read_balances"),
                "Personal finance management",
                NOW.plusSeconds(3600)
        );

        Consent created = service.createConsent(command, tpp("TPP-01"));
        assertThat(created.getConsentId()).startsWith("CONSENT-");
        assertThat(created.getStatus()).isEqualTo(ConsentStatus.PENDING);

        Optional<Consent> authorized = service.authorizeConsent(created.getConsentId(), psu("CUST-1001"));
        assertThat(authorized).isPresent();
        assertThat(authorized.orElseThrow().getStatus()).isEqualTo(ConsentStatus.AUTHORIZED);

        Optional<Consent> revoked = service.revokeConsent(created.getConsentId(), "Customer request", psu("CUST-1001"));
        assertThat(revoked).isPresent();
        assertThat(revoked.orElseThrow().getStatus()).isEqualTo(ConsentStatus.REVOKED);
        assertThat(revoked.orElseThrow().getRevocationReason()).isEqualTo("Customer request");
    }

    @Test
    void shouldListConsentsByCustomer() {
        ConsentStore store = new InMemoryStore();
        ConsentManagementService service = new ConsentManagementService(store, NO_OP_EVENTS, FIXED_CLOCK);

        service.createConsent(new CreateConsentCommand(
                "CUST-2001", "TPP-01", java.util.Set.of("read_accounts"), "PFM", NOW.plusSeconds(7200)), tpp("TPP-01"));
        service.createConsent(new CreateConsentCommand(
                "CUST-2001", "TPP-02", java.util.Set.of("read_transactions"), "PFM", NOW.plusSeconds(7200)), tpp("TPP-02"));
        service.createConsent(new CreateConsentCommand(
                "CUST-OTHER", "TPP-03", java.util.Set.of("read_accounts"), "PFM", NOW.plusSeconds(7200)), tpp("TPP-03"));

        List<Consent> consents = service.listConsentsByCustomer("CUST-2001", psu("CUST-2001"));
        assertThat(consents).hasSize(2);
    }

    @Test
    void shouldRejectConsentWithInvalidPermissions() {
        ConsentStore store = new InMemoryStore();
        ConsentManagementService service = new ConsentManagementService(store, NO_OP_EVENTS, FIXED_CLOCK);

        assertThatThrownBy(() -> service.createConsent(new CreateConsentCommand(
                "CUST-3001",
                "TPP-01",
                Set.of("ReadAdminData"),
                "PFM",
                NOW.plusSeconds(7200)
        ), tpp("TPP-01")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("invalid scope");
    }

    @Test
    void shouldPersistExpiredStateAndBlockAuthorization() {
        MutableClock clock = new MutableClock(NOW);
        InMemoryStore store = new InMemoryStore();
        ConsentManagementService service = new ConsentManagementService(store, NO_OP_EVENTS, clock);

        Consent created = service.createConsent(new CreateConsentCommand(
                "CUST-3002",
                "TPP-01",
                Set.of("ReadAccounts"),
                "PFM",
                NOW.plusSeconds(30)
        ), tpp("TPP-01"));

        clock.setInstant(NOW.plusSeconds(31));
        int savesBefore = store.saves();

        assertThatThrownBy(() -> service.authorizeConsent(created.getConsentId(), psu("CUST-3002")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("expired");

        assertThat(store.saves()).as("the EXPIRED transition is saved before the rejection").isEqualTo(savesBefore + 1);
        Consent persisted = store.findById(created.getConsentId()).orElseThrow();
        assertThat(persisted.getStatus()).isEqualTo(ConsentStatus.EXPIRED);
    }

    @Test
    void getConsentDoesNotPersistOrPublishExpiry() {
        MutableClock clock = new MutableClock(NOW);
        InMemoryStore store = new InMemoryStore();
        List<ConsentLifecycleEvent> events = new ArrayList<>();
        ConsentManagementService service = new ConsentManagementService(store, events::add, clock);
        Consent created = service.createConsent(new CreateConsentCommand(
                "CUST-3003", "TPP-01", Set.of("ReadAccounts"), "PFM", NOW.plusSeconds(10)), tpp("TPP-01"));
        service.authorizeConsent(created.getConsentId(), psu("CUST-3003"));
        int savesBefore = store.saves();
        List<ConsentLifecycleEvent> eventsBefore = List.copyOf(events);

        clock.setInstant(NOW.plusSeconds(20));
        Optional<Consent> fetched = service.getConsent(created.getConsentId(), tpp("TPP-01"));

        assertThat(fetched).isPresent();
        assertThat(fetched.orElseThrow().statusAt(clock.instant())).isEqualTo(ConsentStatus.EXPIRED);
        assertThat(store.saves()).as("a read never writes").isEqualTo(savesBefore);
        assertThat(events).as("a read never publishes").isEqualTo(eventsBefore);
        assertThat(store.findById(created.getConsentId()).orElseThrow().getStatus())
                .isEqualTo(ConsentStatus.AUTHORIZED);
    }

    @Test
    void listDoesNotWrite() {
        MutableClock clock = new MutableClock(NOW);
        InMemoryStore store = new InMemoryStore();
        List<ConsentLifecycleEvent> events = new ArrayList<>();
        ConsentManagementService service = new ConsentManagementService(store, events::add, clock);
        Consent created = service.createConsent(new CreateConsentCommand(
                "CUST-3006", "TPP-01", Set.of("ReadAccounts"), "PFM", NOW.plusSeconds(10)), tpp("TPP-01"));
        int savesBefore = store.saves();
        int eventsBefore = events.size();

        clock.setInstant(NOW.plusSeconds(20));
        List<Consent> listed = service.listConsentsByCustomer("CUST-3006", psu("CUST-3006"));

        assertThat(listed).singleElement()
                .satisfies(consent -> assertThat(consent.statusAt(clock.instant())).isEqualTo(ConsentStatus.EXPIRED));
        assertThat(store.saves()).isEqualTo(savesBefore);
        assertThat(events).hasSize(eventsBefore);
        assertThat(store.findById(created.getConsentId()).orElseThrow().getStatus())
                .isEqualTo(ConsentStatus.PENDING);
    }

    @Test
    void authorizeOnExpiredPublishesDeterministicExpiredEvent() {
        MutableClock clock = new MutableClock(NOW);
        InMemoryStore store = new InMemoryStore();
        List<ConsentLifecycleEvent> events = new ArrayList<>();
        ConsentManagementService service = new ConsentManagementService(store, events::add, clock);
        Consent created = service.createConsent(new CreateConsentCommand(
                "CUST-3007", "TPP-01", Set.of("ReadAccounts"), "PFM", NOW.plusSeconds(30)), tpp("TPP-01"));
        events.clear();

        clock.setInstant(NOW.plusSeconds(95));
        assertThatThrownBy(() -> service.authorizeConsent(created.getConsentId(), psu("CUST-3007")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("expired");
        clock.setInstant(NOW.plusSeconds(400));
        assertThatThrownBy(() -> service.authorizeConsent(created.getConsentId(), psu("CUST-3007")))
                .isInstanceOf(IllegalStateException.class);

        Consent stored = store.findById(created.getConsentId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(ConsentStatus.EXPIRED);
        assertThat(events).as("the EXPIRED fact is recorded once").singleElement().satisfies(event -> {
            assertThat(event.eventType()).isEqualTo(ConsentEventType.EXPIRED);
            assertThat(event.eventId()).isEqualTo(ConsentLifecycleEvent.expired(stored).eventId());
            assertThat(event.occurredAt()).isEqualTo(NOW.plusSeconds(30));
        });
    }

    @Test
    void authorizeOnRevokedConsentWritesAndPublishesNothing() {
        InMemoryStore store = new InMemoryStore();
        List<ConsentLifecycleEvent> events = new ArrayList<>();
        ConsentManagementService service = new ConsentManagementService(store, events::add, FIXED_CLOCK);
        Consent consent = service.createConsent(new CreateConsentCommand(
                "CUST-3010", "TPP-01", Set.of("ReadAccounts"), "PFM", NOW.plusSeconds(7200)), tpp("TPP-01"));
        service.revokeConsent(consent.getConsentId(), "Customer request", psu("CUST-3010"));
        int savesBefore = store.saves();
        int eventsBefore = events.size();

        assertThatThrownBy(() -> service.authorizeConsent(consent.getConsentId(), psu("CUST-3010")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("revoked");

        assertThat(store.saves()).isEqualTo(savesBefore);
        assertThat(events).hasSize(eventsBefore);
    }

    @Test
    void mutatingCommandsUseLockingRead() {
        InMemoryStore store = new InMemoryStore();
        ConsentManagementService service = new ConsentManagementService(store, NO_OP_EVENTS, FIXED_CLOCK);
        Consent consent = service.createConsent(new CreateConsentCommand(
                "CUST-3008", "TPP-01", Set.of("ReadAccounts"), "PFM", NOW.plusSeconds(7200)), tpp("TPP-01"));

        service.authorizeConsent(consent.getConsentId(), psu("CUST-3008"));
        service.revokeConsent(consent.getConsentId(), "Customer request", psu("CUST-3008"));

        assertThat(store.lockingReads()).isEqualTo(2);
        assertThat(store.plainReads()).as("authorize and revoke never read without the row lock").isZero();

        service.getConsent(consent.getConsentId(), psu("CUST-3008"));
        assertThat(store.lockingReads()).as("reads take no lock").isEqualTo(2);
    }

    @Test
    void canIssueAuthorizationCodeRequiresActiveConsentSameParticipantAndScopes() {
        MutableClock clock = new MutableClock(NOW);
        InMemoryStore store = new InMemoryStore();
        ConsentManagementService service = new ConsentManagementService(store, NO_OP_EVENTS, clock);
        String active = authorizedConsent(service, "CUST-3004", NOW.plusSeconds(7200));
        String expiring = authorizedConsent(service, "CUST-3009", NOW.plusSeconds(10));
        String revoked = authorizedConsent(service, "CUST-3005", NOW.plusSeconds(7200));
        service.revokeConsent(revoked, "Customer requested revocation", tpp("TPP-02"));

        assertThat(service.canIssueAuthorizationCode(active, "TPP-02", Set.of("read_accounts"))).isTrue();
        assertThat(service.canIssueAuthorizationCode(active, "TPP-02", Set.of("read_transactions")))
                .as("scope not granted")
                .isFalse();
        assertThat(service.canIssueAuthorizationCode(active, "TPP-OTHER", Set.of("read_accounts")))
                .as("consent held by another participant")
                .isFalse();
        assertThat(service.canIssueAuthorizationCode(active, " ", Set.of("read_accounts"))).isFalse();
        assertThat(service.canIssueAuthorizationCode(active, null, Set.of("read_accounts"))).isFalse();
        assertThat(service.canIssueAuthorizationCode(revoked, "TPP-02", Set.of("read_accounts")))
                .as("revoked")
                .isFalse();

        clock.setInstant(NOW.plusSeconds(10));
        assertThat(service.canIssueAuthorizationCode(expiring, "TPP-02", Set.of("read_accounts")))
                .as("past expiry although EXPIRED is not stored yet")
                .isFalse();
        assertThat(store.findById(expiring).orElseThrow().getStatus()).isEqualTo(ConsentStatus.AUTHORIZED);
    }

    @Test
    void canIssueAuthorizationCodeUsesLockingReadAndNeverWrites() {
        MutableClock clock = new MutableClock(NOW);
        InMemoryStore store = new InMemoryStore();
        AtomicInteger events = new AtomicInteger();
        ConsentManagementService service = new ConsentManagementService(store, event -> events.incrementAndGet(), clock);
        String consentId = authorizedConsent(service, "CUST-3010", NOW.plusSeconds(10));
        int savesBefore = store.saves();
        int eventsBefore = events.get();
        int plainReadsBefore = store.plainReads();

        assertThat(service.canIssueAuthorizationCode(consentId, "TPP-02", Set.of("read_accounts"))).isTrue();
        clock.setInstant(NOW.plusSeconds(10));
        assertThat(service.canIssueAuthorizationCode(consentId, "TPP-02", Set.of("read_accounts"))).isFalse();

        assertThat(store.shareReads())
                .as("the consent is read under a share lock that holds until the caller's transaction ends")
                .isEqualTo(2);
        assertThat(store.plainReads()).as("no unlocked read").isEqualTo(plainReadsBefore);
        assertThat(store.saves()).as("the check never writes, not even EXPIRED").isEqualTo(savesBefore);
        assertThat(events.get()).isEqualTo(eventsBefore);
    }

    @Test
    void shouldReturnFalseForUnknownConsentInScopeValidation() {
        ConsentStore store = new InMemoryStore();
        ConsentManagementService service = new ConsentManagementService(store, NO_OP_EVENTS, FIXED_CLOCK);

        assertThatCode(() -> assertThat(service.canIssueAuthorizationCode(
                "CONSENT-UNKNOWN",
                "TPP-01",
                Set.of("read_accounts")
        )).isFalse()).doesNotThrowAnyException();
    }

    @Test
    void shouldReturnFalseForBlankConsentIdInScopeValidation() {
        ConsentStore store = new InMemoryStore();
        ConsentManagementService service = new ConsentManagementService(store, NO_OP_EVENTS, FIXED_CLOCK);

        assertThat(service.canIssueAuthorizationCode(" ", "TPP-01", Set.of("read_accounts"))).isFalse();
    }

    @Test
    void getConsentReturnsEmptyForNonOwningParticipant() {
        MutableClock clock = new MutableClock(NOW);
        InMemoryStore store = new InMemoryStore();
        ConsentManagementService service = new ConsentManagementService(store, NO_OP_EVENTS, clock);
        Consent consent = service.createConsent(new CreateConsentCommand(
                "CUST-4001", "TPP-01", Set.of("ReadAccounts"), "PFM", NOW.plusSeconds(10)), tpp("TPP-01"));
        clock.setInstant(NOW.plusSeconds(20));
        int savesBefore = store.saves();

        assertThat(service.getConsent(consent.getConsentId(), tpp("TPP-OTHER"))).isEmpty();
        assertThat(service.getConsent(consent.getConsentId(), psu("CUST-OTHER"))).isEmpty();
        assertThat(service.getConsent(consent.getConsentId(), new ConsentRequester("CUST-4001", "TPP-OTHER", false, true)))
                .as("a TPP of another participant presenting the customer's subject")
                .isEmpty();
        assertThat(store.saves()).as("a non-visible consent is never written").isEqualTo(savesBefore);
        assertThat(service.getConsent(consent.getConsentId(), psu("CUST-4001"))).isPresent();
    }

    @Test
    void listConsentsByCustomerRejectsOtherCustomer() {
        ConsentManagementService service = new ConsentManagementService(new InMemoryStore(), NO_OP_EVENTS, FIXED_CLOCK);
        service.createConsent(new CreateConsentCommand(
                "CUST-4002", "TPP-01", Set.of("ReadAccounts"), "PFM", NOW.plusSeconds(7200)), tpp("TPP-01"));

        assertThatThrownBy(() -> service.listConsentsByCustomer("CUST-4002", psu("CUST-OTHER")))
                .isInstanceOf(ConsentAccessDeniedException.class);
        assertThatThrownBy(() -> service.listConsentsByCustomer("CUST-4002",
                new ConsentRequester("CUST-4002", "TPP-01", false, true)))
                .as("a TPP token carrying the customer's subject")
                .isInstanceOf(ConsentAccessDeniedException.class);
        assertThatThrownBy(() -> service.listConsentsByCustomer(null, psu("CUST-4002")))
                .isInstanceOf(ConsentAccessDeniedException.class);
    }

    @Test
    void authorizeRejectsTppRequester() {
        InMemoryStore store = new InMemoryStore();
        AtomicInteger events = new AtomicInteger();
        ConsentManagementService service = new ConsentManagementService(store, event -> events.incrementAndGet(), FIXED_CLOCK);
        Consent consent = service.createConsent(new CreateConsentCommand(
                "CUST-4003", "TPP-01", Set.of("ReadAccounts"), "PFM", NOW.plusSeconds(7200)), tpp("TPP-01"));
        int savesBefore = store.saves();
        int eventsBefore = events.get();

        assertThatThrownBy(() -> service.authorizeConsent(consent.getConsentId(), tpp("TPP-01")))
                .isInstanceOf(ConsentAccessDeniedException.class);
        assertThatThrownBy(() -> service.authorizeConsent(consent.getConsentId(),
                new ConsentRequester("CUST-4003", "consent-portal", true, false)))
                .as("first-party channel without SCA")
                .isInstanceOf(ConsentAccessDeniedException.class);

        assertThat(store.saves()).isEqualTo(savesBefore);
        assertThat(events.get()).isEqualTo(eventsBefore);
        assertThat(store.findById(consent.getConsentId()).orElseThrow().getStatus()).isEqualTo(ConsentStatus.PENDING);
    }

    @Test
    void authorizeAndRevokeReturnEmptyForRequestersThatCannotSeeTheConsent() {
        InMemoryStore store = new InMemoryStore();
        ConsentManagementService service = new ConsentManagementService(store, NO_OP_EVENTS, FIXED_CLOCK);
        Consent consent = service.createConsent(new CreateConsentCommand(
                "CUST-4004", "TPP-01", Set.of("ReadAccounts"), "PFM", NOW.plusSeconds(7200)), tpp("TPP-01"));
        int savesBefore = store.saves();

        assertThat(service.authorizeConsent(consent.getConsentId(), psu("CUST-OTHER"))).isEmpty();
        assertThat(service.revokeConsent(consent.getConsentId(), "Not mine", tpp("TPP-OTHER"))).isEmpty();
        assertThat(service.revokeConsent(consent.getConsentId(), "Not mine", psu("CUST-OTHER"))).isEmpty();

        assertThat(store.saves()).isEqualTo(savesBefore);
        assertThat(store.findById(consent.getConsentId()).orElseThrow().getStatus()).isEqualTo(ConsentStatus.PENDING);
    }

    @Test
    void createRejectsRequesterThatIsNotTheConsentParticipant() {
        InMemoryStore store = new InMemoryStore();
        ConsentManagementService service = new ConsentManagementService(store, NO_OP_EVENTS, FIXED_CLOCK);

        assertThatThrownBy(() -> service.createConsent(new CreateConsentCommand(
                "CUST-4005", "TPP-02", Set.of("ReadAccounts"), "PFM", NOW.plusSeconds(7200)), tpp("TPP-01")))
                .isInstanceOf(ConsentAccessDeniedException.class);
        assertThat(store.saves()).isZero();
    }

    private static String authorizedConsent(ConsentManagementService service, String customerId, Instant expiresAt) {
        Consent consent = service.createConsent(new CreateConsentCommand(
                customerId, "TPP-02", Set.of("ReadAccounts", "ReadBalances"), "PFM", expiresAt), tpp("TPP-02"));
        service.authorizeConsent(consent.getConsentId(), psu(customerId));
        return consent.getConsentId();
    }

    private static ConsentRequester tpp(String participantId) {
        return new ConsentRequester(null, participantId, false, false);
    }

    private static ConsentRequester psu(String customerId) {
        return new ConsentRequester(customerId, "consent-portal", true, true);
    }

    /**
     * Stores and hands out snapshots, like the JPA adapter's detached copies: the service's aggregate is never the
     * stored one, so a state change reaches the store only through {@link #save(Consent)} (Khorikov: a fake must
     * not share mutable state with the system under test).
     */
    private static final class InMemoryStore implements ConsentStore {
        private final ConcurrentHashMap<String, Consent> data = new ConcurrentHashMap<>();
        private final AtomicInteger saves = new AtomicInteger();
        private final AtomicInteger plainReads = new AtomicInteger();
        private final AtomicInteger lockingReads = new AtomicInteger();
        private final AtomicInteger shareReads = new AtomicInteger();

        @Override
        public Consent save(Consent consent) {
            saves.incrementAndGet();
            data.put(consent.getConsentId(), snapshot(consent));
            return snapshot(consent);
        }

        private static Consent snapshot(Consent consent) {
            return Consent.restore(
                    consent.getConsentId(),
                    consent.getCustomerId(),
                    consent.getParticipantId(),
                    Set.copyOf(consent.getScopes()),
                    consent.getPurpose(),
                    consent.getCreatedAt(),
                    consent.getExpiresAt(),
                    consent.getStatus(),
                    consent.getAuthorizedAt(),
                    consent.getRevokedAt(),
                    consent.getRevocationReason());
        }

        private Optional<Consent> stored(String consentId) {
            return Optional.ofNullable(data.get(consentId)).map(InMemoryStore::snapshot);
        }

        int saves() {
            return saves.get();
        }

        int plainReads() {
            return plainReads.get();
        }

        int lockingReads() {
            return lockingReads.get();
        }

        int shareReads() {
            return shareReads.get();
        }

        @Override
        public Optional<Consent> findById(String consentId) {
            plainReads.incrementAndGet();
            return stored(consentId);
        }

        @Override
        public Optional<Consent> findByIdForUpdate(String consentId) {
            lockingReads.incrementAndGet();
            return stored(consentId);
        }

        @Override
        public Optional<Consent> findByIdForShare(String consentId) {
            shareReads.incrementAndGet();
            return stored(consentId);
        }

        @Override
        public Optional<Consent> claimNextDueForExpiry(Instant now) {
            throw new UnsupportedOperationException("the expiry sweep is covered by ConsentExpiryServiceTest");
        }

        @Override
        public List<Consent> findByCustomerId(String customerId) {
            List<Consent> consents = new ArrayList<>();
            for (Consent consent : data.values()) {
                if (customerId.equals(consent.getCustomerId())) {
                    consents.add(snapshot(consent));
                }
            }
            return consents;
        }
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        private MutableClock(Instant initial) {
            this.current = initial;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }

        private void setInstant(Instant newCurrent) {
            this.current = newCurrent;
        }
    }
}
