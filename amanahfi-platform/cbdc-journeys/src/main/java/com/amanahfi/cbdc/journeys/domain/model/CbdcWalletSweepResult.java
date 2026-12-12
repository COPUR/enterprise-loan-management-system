package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

/** Outcome of an explicit reverse-waterfall sweep from CBDC wallet to linked deposit account. */
public record CbdcWalletSweepResult(
        String executionId,
        String walletId,
        String depositAccountId,
        BigInteger sweptToDepositMinor,
        BigInteger walletBalanceMinor,
        BigInteger depositBalanceAfterMinor,
        String currency,
        String auditId,
        String traceparent,
        boolean idempotentReplay,
        Instant occurredAt
) {
    public CbdcWalletSweepResult asReplay() {
        return new CbdcWalletSweepResult(
                executionId, walletId, depositAccountId, sweptToDepositMinor, walletBalanceMinor,
                depositBalanceAfterMinor, currency, auditId, traceparent, true, occurredAt
        );
    }
}
