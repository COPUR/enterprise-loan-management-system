package com.enterprise.openfinance.consentauthorization.infrastructure.event;

import com.enterprise.openfinance.consentauthorization.domain.event.ConsentEventType;
import com.enterprise.openfinance.consentauthorization.domain.event.ConsentLifecycleEvent;
import com.enterprise.openfinance.consentauthorization.domain.model.ConsentStatus;
import com.enterprise.openfinance.consentauthorization.infrastructure.config.TenancyProperties;
import com.enterprise.openfinance.consentauthorization.infrastructure.observability.EventContextKeys;
import com.enterprise.openfinance.consentauthorization.infrastructure.persistence.ConsentOutboxJpaEntity;
import com.enterprise.openfinance.consentauthorization.infrastructure.persistence.ConsentOutboxJpaRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.MDC;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.util.ReflectionTestUtils.getField;

@Tag("unit")
class TransactionalOutboxConsentEventAdapterTest {

    private static final ConsentLifecycleEvent EVENT = new ConsentLifecycleEvent(
            UUID.fromString("5a0e7c3b-2d1f-4e6a-9b8c-7d6e5f4a3b2c"),
            ConsentEventType.AUTHORIZED,
            "CONSENT-2",
            "CUST-2",
            "TPP-2",
            Set.of("READACCOUNTS"),
            ConsentStatus.AUTHORIZED,
            null,
            Instant.parse("2026-02-09T10:05:00Z"));

    private final ConsentOutboxJpaRepository repository = mock(ConsentOutboxJpaRepository.class);
    private final TransactionalOutboxConsentEventAdapter adapter = new TransactionalOutboxConsentEventAdapter(
            repository,
            new OutboxEventMetadataProvider(new TenancyProperties("TEST-LFI")));

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void outboxRowCarriesTenantAndCorrelationFromRequestContext() {
        String interactionId = UUID.randomUUID().toString();
        String causationId = UUID.randomUUID().toString();
        String traceparent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
        MDC.put(EventContextKeys.CORRELATION_ID, interactionId);
        MDC.put(EventContextKeys.TENANT_ID, "TEST-LFI");
        MDC.put(EventContextKeys.CAUSATION_ID, causationId);
        MDC.put(EventContextKeys.TRACEPARENT, traceparent);
        when(repository.existsById(EVENT.eventId())).thenReturn(false);

        adapter.publish(EVENT);

        ArgumentCaptor<ConsentOutboxJpaEntity> saved = ArgumentCaptor.forClass(ConsentOutboxJpaEntity.class);
        verify(repository).saveAndFlush(saved.capture());
        ConsentOutboxJpaEntity row = saved.getValue();
        assertThat(getField(row, "tenantId")).isEqualTo("TEST-LFI");
        assertThat(getField(row, "correlationId")).isEqualTo(interactionId);
        assertThat(getField(row, "causationId")).isEqualTo(causationId);
        assertThat(getField(row, "traceparent")).isEqualTo(traceparent);
        assertThat(getField(row, "id")).isEqualTo(EVENT.eventId());
        assertThat(getField(row, "idempotencyKey")).isEqualTo(EVENT.eventId());
        assertThat(getField(row, "eventType")).isEqualTo("ConsentAuthorized");
    }

    @Test
    void outboxRowWithoutRequestContextUsesConfiguredTenant() {
        when(repository.existsById(EVENT.eventId())).thenReturn(false);

        adapter.publish(EVENT);

        ArgumentCaptor<ConsentOutboxJpaEntity> saved = ArgumentCaptor.forClass(ConsentOutboxJpaEntity.class);
        verify(repository).saveAndFlush(saved.capture());
        assertThat(getField(saved.getValue(), "tenantId")).isEqualTo("TEST-LFI");
        assertThat(getField(saved.getValue(), "correlationId")).isEqualTo(EVENT.eventId().toString());
    }

    @Test
    void alreadyRecordedEventIsNotInsertedTwice() {
        when(repository.existsById(EVENT.eventId())).thenReturn(true);

        adapter.publish(EVENT);

        verify(repository, never()).saveAndFlush(any());
    }
}
