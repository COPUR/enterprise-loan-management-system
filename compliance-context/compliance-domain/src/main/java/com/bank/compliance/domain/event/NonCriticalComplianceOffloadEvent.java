package com.bank.compliance.domain.event;

import com.bank.compliance.domain.ComplianceDecision;
import com.bank.compliance.domain.tier.ComplianceCheckTier;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Domain event carrying non-critical compliance enrichment and analytics checks
 * offloaded asynchronously after critical synchronous screening completes.
 */
public record NonCriticalComplianceOffloadEvent(
        String eventId,
        String transactionId,
        String customerId,
        ComplianceCheckTier executionTier,
        ComplianceDecision decision,
        List<String> offloadedChecks,
        String traceparent,
        Instant occurredAt
) {
    private static final Pattern W3C_TRACEPARENT =
            Pattern.compile("^00-[0-9a-f]{32}-[0-9a-f]{16}-[0-9a-f]{2}$");
    private static final String ZERO_TRACE_ID = "00000000000000000000000000000000";
    private static final String ZERO_SPAN_ID = "0000000000000000";

    public NonCriticalComplianceOffloadEvent {
        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("eventId is required");
        }
        if (transactionId == null || transactionId.isBlank()) {
            throw new IllegalArgumentException("transactionId is required");
        }
        if (customerId == null || customerId.isBlank()) {
            throw new IllegalArgumentException("customerId is required");
        }
        Objects.requireNonNull(executionTier, "executionTier is required");
        Objects.requireNonNull(decision, "decision is required");
        Objects.requireNonNull(offloadedChecks, "offloadedChecks is required");
        if (offloadedChecks.isEmpty()) {
            throw new IllegalArgumentException("offloadedChecks must not be empty");
        }
        offloadedChecks = List.copyOf(offloadedChecks);
        validateTraceparent(traceparent);
        Objects.requireNonNull(occurredAt, "occurredAt is required");
    }

    public static NonCriticalComplianceOffloadEvent of(
            String transactionId,
            String customerId,
            ComplianceCheckTier executionTier,
            ComplianceDecision decision,
            List<String> offloadedChecks,
            String traceparent
    ) {
        return new NonCriticalComplianceOffloadEvent(
                UUID.randomUUID().toString(),
                transactionId,
                customerId,
                executionTier,
                decision,
                offloadedChecks,
                traceparent,
                Instant.now()
        );
    }

    private static void validateTraceparent(String traceparent) {
        if (traceparent == null || !W3C_TRACEPARENT.matcher(traceparent).matches()) {
            throw new IllegalArgumentException("traceparent must conform to W3C format");
        }
        String traceId = traceparent.substring(3, 35);
        String spanId = traceparent.substring(36, 52);
        if (ZERO_TRACE_ID.equals(traceId) || ZERO_SPAN_ID.equals(spanId)) {
            throw new IllegalArgumentException("traceparent must not contain all-zero traceId or spanId");
        }
    }
}
