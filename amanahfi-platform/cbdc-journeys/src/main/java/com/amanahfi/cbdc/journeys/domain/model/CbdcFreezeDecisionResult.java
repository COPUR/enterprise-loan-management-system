package com.amanahfi.cbdc.journeys.domain.model;

import java.time.Instant;

public record CbdcFreezeDecisionResult(
        String auditId,
        String walletId,
        String decision,
        String reason,
        boolean frozen,
        String actorId,
        String traceparent,
        boolean idempotentReplay,
        Instant occurredAt
) {
    public CbdcFreezeDecisionResult asReplay() {
        return new CbdcFreezeDecisionResult(
                auditId, walletId, decision, reason, frozen, actorId, traceparent, true, occurredAt
        );
    }
}
