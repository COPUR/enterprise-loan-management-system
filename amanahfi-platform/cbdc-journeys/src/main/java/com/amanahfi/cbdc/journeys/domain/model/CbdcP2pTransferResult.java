package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

/**
 * Application result returned for settled or replayed CB-J4-P2P transfers.
 */
public record CbdcP2pTransferResult(
        String executionId,
        String transferId,
        String sourceWalletId,
        String targetWalletId,
        BigInteger amountMinor,
        BigInteger creditedTargetMinor,
        BigInteger sweptToDepositMinor,
        BigInteger sourceBalanceAfterMinor,
        BigInteger targetBalanceAfterMinor,
        String currency,
        String status,
        String auditId,
        String confirmationEventId,
        String traceparent,
        boolean idempotentReplay,
        Instant occurredAt
) {
    public CbdcP2pTransferResult asReplay() {
        return new CbdcP2pTransferResult(
                executionId,
                transferId,
                sourceWalletId,
                targetWalletId,
                amountMinor,
                creditedTargetMinor,
                sweptToDepositMinor,
                sourceBalanceAfterMinor,
                targetBalanceAfterMinor,
                currency,
                status,
                auditId,
                confirmationEventId,
                traceparent,
                true,
                occurredAt
        );
    }
}
