package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

public record CbdcIncomingTransferResult(
        String executionId,
        String transferId,
        String walletId,
        String linkedDepositAccountId,
        String status,
        BigInteger receivedMinor,
        BigInteger creditedWalletMinor,
        BigInteger sweptToDepositMinor,
        BigInteger walletBalanceAfterMinor,
        BigInteger depositBalanceAfterMinor,
        String currency,
        String auditId,
        String traceparent,
        boolean idempotentReplay,
        Instant occurredAt
) {
    public CbdcIncomingTransferResult asReplay() {
        return new CbdcIncomingTransferResult(
                executionId, transferId, walletId, linkedDepositAccountId, status,
                receivedMinor, creditedWalletMinor, sweptToDepositMinor,
                walletBalanceAfterMinor, depositBalanceAfterMinor,
                currency, auditId, traceparent, true, occurredAt
        );
    }
}
