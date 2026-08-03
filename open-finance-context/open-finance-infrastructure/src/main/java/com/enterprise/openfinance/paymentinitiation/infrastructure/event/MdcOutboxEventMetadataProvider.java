package com.enterprise.openfinance.paymentinitiation.infrastructure.event;

import com.enterprise.openfinance.paymentinitiation.domain.event.PaymentSubmittedEvent;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "open-finance.persistence", name = "mode", havingValue = "jpa")
public class MdcOutboxEventMetadataProvider implements OutboxEventMetadataProvider {

    private final Tracer tracer;

    public MdcOutboxEventMetadataProvider(Tracer tracer) {
        this.tracer = tracer;
    }

    @Override
    public OutboxEventMetadata metadataFor(PaymentSubmittedEvent event) {
        return new OutboxEventMetadata(
                valueOrDefault("tenantId", "default"),
                valueOrDefault("correlationId", event.paymentId()),
                MDC.get("causationId"),
                currentTraceparent()
        );
    }

    private String currentTraceparent() {
        Span currentSpan = tracer.currentSpan();
        if (currentSpan == null) {
            return MDC.get("traceparent");
        }
        TraceContext context = currentSpan.context();
        String traceId = context.traceId();
        if (traceId.length() == 16) {
            traceId = "0000000000000000" + traceId;
        }
        String flags = Boolean.TRUE.equals(context.sampled()) ? "01" : "00";
        return "00-" + traceId + "-" + context.spanId() + "-" + flags;
    }

    private static String valueOrDefault(String key, String fallback) {
        String value = MDC.get(key);
        return value == null || value.isBlank() ? fallback : value;
    }
}
