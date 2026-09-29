package com.enterprise.openfinance.paymentinitiation.infrastructure.event;

import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentInitiation;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentStatus;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentTransaction;
import com.enterprise.openfinance.paymentinitiation.infrastructure.security.TenantBinding;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.slf4j.MDC;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("unit")
class MdcOutboxEventMetadataProviderTest {

    private final Tracer tracer = mock(Tracer.class);
    private final MdcOutboxEventMetadataProvider provider =
            new MdcOutboxEventMetadataProvider(tracer, new TenantBinding("tenant-a"));

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void shouldPromoteRequestContextAndProvideSafeFallbacks() {
        PaymentTransaction payment = payment();
        assertThat(provider.metadataFor(payment.submittedEvent()))
                .isEqualTo(new OutboxEventMetadata("tenant-a", payment.paymentId(), null, null));

        MDC.put("correlationId", "0f6c1d2e-3b4a-4c5d-8e9f-a0b1c2d3e4f5");
        MDC.put("causationId", "87396a5c-3acf-41bf-a82c-c5b01a3f7d15");
        MDC.put("traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        assertThat(provider.metadataFor(payment.submittedEvent()))
                .isEqualTo(new OutboxEventMetadata(
                        "tenant-a",
                        "0f6c1d2e-3b4a-4c5d-8e9f-a0b1c2d3e4f5",
                        "87396a5c-3acf-41bf-a82c-c5b01a3f7d15",
                        "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"
                ));
    }

    @Test
    void shouldUseDeploymentBoundTenantAndIgnoreMdc() {
        MDC.put("tenantId", "attacker");

        assertThat(provider.metadataFor(payment().submittedEvent()).tenantId()).isEqualTo("tenant-a");
    }

    @Test
    void shouldPreferTheActiveSpanAndPreserveItsSamplingDecision() {
        Span span = mock(Span.class);
        TraceContext context = mock(TraceContext.class);
        when(tracer.currentSpan()).thenReturn(span);
        when(span.context()).thenReturn(context);
        when(context.traceId()).thenReturn("4bf92f3577b34da6a3ce929d0e0e4736");
        when(context.spanId()).thenReturn("00f067aa0ba902b7");
        when(context.sampled()).thenReturn(true);
        MDC.put("traceparent", "00-aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa-bbbbbbbbbbbbbbbb-00");

        assertThat(provider.metadataFor(payment().submittedEvent()).traceparent())
                .isEqualTo("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
    }

    @Test
    void shouldPadLegacySixtyFourBitTraceIdsAndMarkUnsampledSpans() {
        Span span = mock(Span.class);
        TraceContext context = mock(TraceContext.class);
        when(tracer.currentSpan()).thenReturn(span);
        when(span.context()).thenReturn(context);
        when(context.traceId()).thenReturn("a3ce929d0e0e4736");
        when(context.spanId()).thenReturn("00f067aa0ba902b7");
        when(context.sampled()).thenReturn(false);

        assertThat(provider.metadataFor(payment().submittedEvent()).traceparent())
                .isEqualTo("00-0000000000000000a3ce929d0e0e4736-00f067aa0ba902b7-00");
    }

    private static PaymentTransaction payment() {
        PaymentInitiation initiation = new PaymentInitiation(
                "instruction-1", "end-to-end-1", "debtor-1", new BigDecimal("100.00"),
                "AED", "IBAN", "AE120001000000123456789", "Private Person", null
        );
        return PaymentTransaction.create(
                "consent-1", "tpp-1", "key-1",
                PaymentStatus.ACCEPTED_SETTLEMENT_IN_PROCESS,
                initiation,
                Instant.parse("2026-08-02T10:00:00Z")
        );
    }
}
