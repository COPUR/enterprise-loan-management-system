package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

public record CbdcMbridgePvpSettlementResult(
        String settlementId,
        String executionId,
        String quoteId,
        String sourceWalletId,
        String targetParticipantId,
        String corridor,
        String sourceCurrency,
        String targetCurrency,
        BigInteger aedLegDebitedMinor,
        long fxRateBps,
        BigInteger targetAmountMinor,
        BigInteger sourceBalanceAfterMinor,
        String mbridgeTxRef,
        boolean dryRun,
        String status,
        String auditId,
        String eventId,
        String traceparent,
        boolean idempotentReplay,
        Instant occurredAt
) {
    public CbdcMbridgePvpSettlementResult asReplay() {
        return new CbdcMbridgePvpSettlementResult(
                settlementId, executionId, quoteId, sourceWalletId, targetParticipantId,
                corridor, sourceCurrency, targetCurrency, aedLegDebitedMinor, fxRateBps,
                targetAmountMinor, sourceBalanceAfterMinor, mbridgeTxRef, dryRun, status,
                auditId, eventId, traceparent, true, occurredAt
        );
    }
}
