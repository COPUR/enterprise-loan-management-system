package com.enterprise.openfinance.consentauthorization.infrastructure.observability;

/**
 * MDC keys of the request event context (XD-08). {@link OpenFinanceEventContextFilter} writes them after
 * validation and the outbox metadata provider reads them. The names match the Open Finance provider service so
 * logs and outbox headers correlate across the platform.
 */
public final class EventContextKeys {

    /** The validated or generated {@code X-FAPI-Interaction-ID}; promoted to the {@code correlationId} header. */
    public static final String CORRELATION_ID = "correlationId";

    /** A UUID from {@code X-Causation-ID}; absent when the caller sent none or an invalid value. */
    public static final String CAUSATION_ID = "causationId";

    /** The deployment-configured tenant; never taken from a request header. */
    public static final String TENANT_ID = "tenantId";

    /** The inbound W3C {@code traceparent}, kept only when it has the W3C format. */
    public static final String TRACEPARENT = "traceparent";

    private EventContextKeys() {
    }
}
