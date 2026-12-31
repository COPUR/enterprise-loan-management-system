package com.bank.infrastructure.event;

import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.DomainEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
class JpaEventStoreTest {

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    void shouldExtractRealAggregateRecordIdInsteadOfEventIdPlaceholder() {
        CustomerDomainTestEvent customerEvent = new CustomerDomainTestEvent("evt-101", CustomerId.of("CUST-9001"));
        JpaEventStore.EventEntity customerEntity = new JpaEventStore.EventEntity(customerEvent, objectMapper);

        assertThat(customerEntity.getId()).isNull();
        assertThat(customerEntity.getEventId()).isEqualTo("evt-101");
        assertThat(customerEntity.getAggregateId())
                .isEqualTo("CUST-9001")
                .isNotEqualTo(customerEntity.getEventId());
        assertThat(customerEntity.getEventType()).isEqualTo("CustomerDomainTestEvent");
        assertThat(customerEntity.getEventData()).contains("CUST-9001");
        assertThat(customerEntity.getOccurredOn()).isEqualTo(Instant.parse("2026-12-16T18:00:00Z"));
        assertThat(customerEntity.getVersion()).isEqualTo(1L);

        UUID loanUuid = UUID.fromString("11111111-2222-3333-4444-555555555555");
        LoanDomainTestEvent loanEvent = new LoanDomainTestEvent("evt-102", loanUuid);
        JpaEventStore.EventEntity loanEntity = new JpaEventStore.EventEntity(loanEvent, objectMapper);
        assertThat(loanEntity.getAggregateId()).isEqualTo(loanUuid.toString());

        ExplicitAggregateEvent explicitEvent = new ExplicitAggregateEvent("evt-104", "WAL-555");
        JpaEventStore.EventEntity explicitEntity = new JpaEventStore.EventEntity(explicitEvent, objectMapper);
        assertThat(explicitEntity.getAggregateId()).isEqualTo("WAL-555");

        FallbackSuffixIdEvent suffixEvent = new FallbackSuffixIdEvent("evt-105", "FX-321");
        JpaEventStore.EventEntity suffixEntity = new JpaEventStore.EventEntity(suffixEvent, objectMapper);
        assertThat(suffixEntity.getAggregateId()).isEqualTo("FX-321");

        assertThatThrownBy(() -> new JpaEventStore.EventEntity(new MissingAggregateTestEvent("evt-103"), objectMapper))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JpaEventStore.EventEntity(null, objectMapper))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JpaEventStore.EventEntity(customerEvent, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JpaEventStore.EventEntity(new ExplicitAggregateEvent(" ", "WAL-1"), objectMapper))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> customerEntity.updateAggregateId(" "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> customerEntity.updateAggregateId("evt-101"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldMigrateLegacyPlaceholderAggregateIdsInBoundedBatchAndSupportAllQueries() throws Exception {
        CustomerDomainTestEvent legacySource = new CustomerDomainTestEvent("evt-legacy-1", CustomerId.of("CUST-777"));
        JpaEventStore.EventEntity legacyRow = new JpaEventStore.EventEntity(legacySource, objectMapper);
        var aggField = JpaEventStore.EventEntity.class.getDeclaredField("aggregateId");
        aggField.setAccessible(true);
        aggField.set(legacyRow, "evt-legacy-1");

        JpaEventStore.EventEntity unresolvableRow = new JpaEventStore.EventEntity();
        var eidField = JpaEventStore.EventEntity.class.getDeclaredField("eventId");
        eidField.setAccessible(true);
        eidField.set(unresolvableRow, "evt-legacy-2");
        aggField.set(unresolvableRow, "evt-legacy-2");
        var edataField = JpaEventStore.EventEntity.class.getDeclaredField("eventData");
        edataField.setAccessible(true);
        edataField.set(unresolvableRow, "{bad-json");

        EntityManager em = mock(EntityManager.class);
        TypedQuery<JpaEventStore.EventEntity> query = mock(TypedQuery.class);
        when(em.createQuery(anyString(), eq(JpaEventStore.EventEntity.class))).thenReturn(query);
        when(query.setMaxResults(anyInt())).thenReturn(query);
        when(query.setParameter(anyString(), org.mockito.ArgumentMatchers.any())).thenReturn(query);
        when(query.getResultList()).thenReturn(List.of(legacyRow, unresolvableRow));

        JpaEventStore store = new JpaEventStore(objectMapper);
        var emField = JpaEventStore.class.getDeclaredField("entityManager");
        emField.setAccessible(true);
        emField.set(store, em);

        int migrated = store.migrateLegacyAggregateIds(1000);
        assertThat(migrated).isEqualTo(1);
        assertThat(legacyRow.getAggregateId()).isEqualTo("CUST-777");
        verify(query).setMaxResults(500);

        store.store(List.of(
                new CustomerDomainTestEvent("evt-new-1", CustomerId.of("CUST-888")),
                new CustomerDomainTestEvent("evt-new-2", CustomerId.of("CUST-889"))
        ));
        verify(em, times(2)).persist(org.mockito.ArgumentMatchers.any(JpaEventStore.EventEntity.class));

        // Verify query helpers invoke typed JPQL and map domain events cleanly
        JpaEventStore.EventEntity invalidTypeEntity = new JpaEventStore.EventEntity(legacySource, objectMapper);
        when(query.getResultList()).thenReturn(List.of(invalidTypeEntity));
        assertThatThrownBy(() -> store.getEvents("CUST-777")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> store.getEventsFromVersion("CUST-777", 1L)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> store.getEventsByType(CustomerDomainTestEvent.class)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> store.getEventsByTimeRange(Instant.EPOCH, Instant.now())).isInstanceOf(IllegalStateException.class);

        when(query.getResultList()).thenReturn(List.of());
        assertThat(store.getEvents("CUST-777")).isEmpty();
        assertThat(store.getEventsFromVersion("CUST-777", 1L)).isEmpty();
        assertThat(store.getEventsByType(CustomerDomainTestEvent.class)).isEmpty();
        assertThat(store.getEventsByTimeRange(Instant.EPOCH, Instant.now())).isEmpty();

        assertThatThrownBy(() -> store.migrateLegacyAggregateIds(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> JpaEventStore.resolveAggregateId(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldPreferOwningAggregateIdOverRelatedCustomerIdInEventAndLegacyMigration() throws Exception {
        UUID loanUuid = UUID.fromString("22222222-3333-4444-5555-666666666666");
        LoanDisbursedTestEvent event = new LoanDisbursedTestEvent("evt-disb-1", CustomerId.of("CUST-001"), loanUuid);
        JpaEventStore.EventEntity entity = new JpaEventStore.EventEntity(event, objectMapper);
        assertThat(entity.getAggregateId()).isEqualTo(loanUuid.toString());

        var aggField = JpaEventStore.EventEntity.class.getDeclaredField("aggregateId");
        aggField.setAccessible(true);
        aggField.set(entity, "evt-disb-1");

        EntityManager em = mock(EntityManager.class);
        TypedQuery<JpaEventStore.EventEntity> query = mock(TypedQuery.class);
        when(em.createQuery(anyString(), eq(JpaEventStore.EventEntity.class))).thenReturn(query);
        when(query.setMaxResults(anyInt())).thenReturn(query);
        when(query.getResultList()).thenReturn(List.of(entity));

        JpaEventStore store = new JpaEventStore(objectMapper);
        var emField = JpaEventStore.class.getDeclaredField("entityManager");
        emField.setAccessible(true);
        emField.set(store, em);

        int migrated = store.migrateLegacyAggregateIds(50);
        assertThat(migrated).isEqualTo(1);
        assertThat(entity.getAggregateId()).isEqualTo(loanUuid.toString());
    }

    static class CustomerDomainTestEvent implements DomainEvent {
        private String eventId;
        private CustomerId customerId;
        private Instant occurredOn = Instant.parse("2026-12-16T18:00:00Z");

        CustomerDomainTestEvent() {
        }

        CustomerDomainTestEvent(String eventId, CustomerId customerId) {
            this.eventId = eventId;
            this.customerId = customerId;
        }

        @Override public String getEventId() { return eventId; }
        @Override public Instant getOccurredOn() { return occurredOn; }
        public CustomerId getCustomerId() { return customerId; }
    }

    static class LoanDomainTestEvent implements DomainEvent {
        private String eventId;
        private UUID loanId;
        private Instant occurredOn = Instant.parse("2026-12-16T18:00:00Z");

        LoanDomainTestEvent() {
        }

        LoanDomainTestEvent(String eventId, UUID loanId) {
            this.eventId = eventId;
            this.loanId = loanId;
        }

        @Override public String getEventId() { return eventId; }
        @Override public Instant getOccurredOn() { return occurredOn; }
        public UUID getLoanId() { return loanId; }
    }

    static class ExplicitAggregateEvent implements DomainEvent {
        private final String eventId;
        private final String walletId;

        ExplicitAggregateEvent(String eventId, String walletId) {
            this.eventId = eventId;
            this.walletId = walletId;
        }

        @Override public String getEventId() { return eventId; }
        @Override public String getAggregateId() { return walletId; }
        @Override public Instant getOccurredOn() { return Instant.now(); }
    }

    static class FallbackSuffixIdEvent implements DomainEvent {
        private final String eventId;
        private final String customTradeId;

        FallbackSuffixIdEvent(String eventId, String customTradeId) {
            this.eventId = eventId;
            this.customTradeId = customTradeId;
        }

        @Override public String getEventId() { return eventId; }
        @Override public Instant getOccurredOn() { return Instant.now(); }
        public String getCustomTradeId() { return customTradeId; }
    }

    static class MissingAggregateTestEvent implements DomainEvent {
        private final String eventId;

        MissingAggregateTestEvent(String eventId) {
            this.eventId = eventId;
        }

        @Override public String getEventId() { return eventId; }
        @Override public Instant getOccurredOn() { return Instant.now(); }
    }

    static class LoanDisbursedTestEvent implements DomainEvent {
        private String eventId;
        private CustomerId customerId;
        private UUID loanId;
        private Instant occurredOn = Instant.parse("2026-12-17T06:00:00Z");

        LoanDisbursedTestEvent() {
        }

        LoanDisbursedTestEvent(String eventId, CustomerId customerId, UUID loanId) {
            this.eventId = eventId;
            this.customerId = customerId;
            this.loanId = loanId;
        }

        @Override public String getEventId() { return eventId; }
        @Override public Instant getOccurredOn() { return occurredOn; }
        public CustomerId getCustomerId() { return customerId; }
        public UUID getLoanId() { return loanId; }
    }
}
