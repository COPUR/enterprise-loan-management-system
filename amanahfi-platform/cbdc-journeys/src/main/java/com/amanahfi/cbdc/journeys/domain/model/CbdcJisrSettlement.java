package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;
import java.util.List;

public record CbdcJisrSettlement(
        String settlementId,
        String executionId,
        String corridorId,
        String sourceWalletId,
        String counterpartyCbCode,
        String counterpartyWalletRef,
        String sourceCurrency,
        String targetCurrency,
        BigInteger sourceAmountMinor,
        long fxRateBps,
        BigInteger targetAmountMinor,
        String jisrTxRef,
        boolean dryRun,
        Status status,
        String initiatedBy,
        String hitlChallengeId,
        String complianceHoldReason,
        String complianceDecidedBy,
        Instant complianceDecidedAt,
        String idempotencyKey,
        String reqHash,
        String auditId,
        String eventId,
        String traceparent,
        Instant createdAt,
        Instant settledAt,
        List<Leg> legs
) {
    public enum Status {
        PENDING_HITL,
        SETTLED,
        REJECTED
    }

    public enum LegSide {
        SOURCE_DEBIT,
        TARGET_CREDIT
    }

    public enum LegStatus {
        PENDING_HITL,
        POSTED,
        REVERSED
    }

    public record Leg(
            String legId,
            String settlementId,
            LegSide legSide,
            String ledgerEntryId,
            String currency,
            BigInteger amountMinor,
            LegStatus legStatus,
            Instant postedAt
    ) {
    }
}
