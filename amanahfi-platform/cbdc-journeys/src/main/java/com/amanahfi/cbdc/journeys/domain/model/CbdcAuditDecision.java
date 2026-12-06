package com.amanahfi.cbdc.journeys.domain.model;

import java.time.Instant;

public record CbdcAuditDecision(
        String auditId,
        CbdcJourneyCode journeyCode,
        String decision,
        String reason,
        String agentId,
        String mandateId,
        String walletId,
        String traceparent,
        Instant occurredAt
) {
}
