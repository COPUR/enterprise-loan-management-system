package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

public record CbdcMbridgePvpSettlement(
        String settlementId,
        String executionId,
        String quoteId,
        String sourceWalletId,
        String targetParticipantId,
        String idempotencyKey,
        String corridor,
        String sourceCurrency,
        String targetCurrency,
        BigInteger aedLegDebitedMinor,
        long fxRateBps,
        BigInteger targetAmountMinor,
        String mbridgeTxRef,
        boolean dryRun,
        String status,
        String auditId,
        String eventId,
        String traceparent,
        String reqHash,
        String responseJson,
        Instant occurredAt
) {
}
