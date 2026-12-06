package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

public record CbdcJourneyExecutionResult(
        String executionId,
        CbdcJourneyCode journeyCode,
        String status,
        String walletId,
        String mandateId,
        BigInteger settledMinor,
        BigInteger sweptToDepositMinor,
        BigInteger targetAmountMinor,
        String currency,
        String hitlChallengeId,
        String auditId,
        String traceparent,
        boolean idempotentReplay,
        Instant occurredAt
) {
    public CbdcJourneyExecutionResult asReplay() {
        return new CbdcJourneyExecutionResult(
                executionId,
                journeyCode,
                status,
                walletId,
                mandateId,
                settledMinor,
                sweptToDepositMinor,
                targetAmountMinor,
                currency,
                hitlChallengeId,
                auditId,
                traceparent,
                true,
                occurredAt
        );
    }
}
