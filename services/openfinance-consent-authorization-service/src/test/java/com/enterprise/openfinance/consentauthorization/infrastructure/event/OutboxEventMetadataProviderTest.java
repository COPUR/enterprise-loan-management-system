package com.enterprise.openfinance.consentauthorization.infrastructure.event;

import com.enterprise.openfinance.consentauthorization.domain.event.ConsentEventType;
import com.enterprise.openfinance.consentauthorization.domain.event.ConsentLifecycleEvent;
import com.enterprise.openfinance.consentauthorization.domain.model.ConsentStatus;
import com.enterprise.openfinance.consentauthorization.infrastructure.config.TenancyProperties;
import com.enterprise.openfinance.consentauthorization.infrastructure.observability.EventContextKeys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
class OutboxEventMetadataProviderTest {

    private static final ConsentLifecycleEvent EVENT = new ConsentLifecycleEvent(
            UUID.fromString("7d7b2a8e-1c0f-4a55-9d1e-0f5b8f7e2a11"),
            ConsentEventType.CREATED,
            "CONSENT-1",
            "CUST-1",
            "TPP-1",
            Set.of("READACCOUNTS"),
            ConsentStatus.PENDING,
            null,
            Instant.parse("2026-02-09T10:00:00Z"));

    private final OutboxEventMetadataProvider provider =
            new OutboxEventMetadataProvider(new TenancyProperties("TEST-LFI"));

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void usesFilterMdcKeys() {
        MDC.put(EventContextKeys.CORRELATION_ID, "3f1c1d0e-8a4b-4c1e-9f3a-2b7d6e5c4a10");
        MDC.put(EventContextKeys.TENANT_ID, "LFI-1");
        MDC.put(EventContextKeys.CAUSATION_ID, "0c9a8b7d-6e5f-4a3b-8c2d-1e0f9a8b7c6d");
        MDC.put(EventContextKeys.TRACEPARENT, "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");

        OutboxEventMetadata metadata = provider.metadataFor(EVENT);

        assertThat(metadata.correlationId()).isEqualTo("3f1c1d0e-8a4b-4c1e-9f3a-2b7d6e5c4a10");
        assertThat(metadata.tenantId()).isEqualTo("LFI-1");
        assertThat(metadata.causationId()).isEqualTo("0c9a8b7d-6e5f-4a3b-8c2d-1e0f9a8b7c6d");
        assertThat(metadata.traceparent()).isEqualTo("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
    }

    @Test
    void ignoresLegacySnakeCaseKeys() {
        MDC.put("correlation_id", "legacy-correlation");
        MDC.put("tenant_id", "legacy-tenant");

        OutboxEventMetadata metadata = provider.metadataFor(EVENT);

        assertThat(metadata.correlationId()).isEqualTo(EVENT.eventId().toString());
        assertThat(metadata.tenantId()).isEqualTo("TEST-LFI");
    }

    @Test
    void fallsBackToConfiguredTenantNeverDefault() {
        OutboxEventMetadata metadata = provider.metadataFor(EVENT);

        assertThat(metadata.tenantId()).isEqualTo("TEST-LFI").isNotEqualTo("default");
        assertThat(metadata.correlationId())
                .as("system-initiated events correlate to themselves")
                .isEqualTo(EVENT.eventId().toString());
        assertThat(metadata.causationId()).isNull();
        assertThat(metadata.traceparent()).isNull();
    }

    @Test
    void treatsBlankMdcValuesAsAbsent() {
        MDC.put(EventContextKeys.CORRELATION_ID, " ");
        MDC.put(EventContextKeys.TENANT_ID, "");

        OutboxEventMetadata metadata = provider.metadataFor(EVENT);

        assertThat(metadata.tenantId()).isEqualTo("TEST-LFI");
        assertThat(metadata.correlationId()).isEqualTo(EVENT.eventId().toString());
    }
}
