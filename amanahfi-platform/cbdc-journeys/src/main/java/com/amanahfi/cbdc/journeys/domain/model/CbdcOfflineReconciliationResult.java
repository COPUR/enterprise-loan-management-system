package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

public record CbdcOfflineReconciliationResult(
        String voucherId,
        String executionId,
        String payerWalletId,
        String payeeWalletId,
        String deviceId,
        long counterNonce,
        BigInteger amountMinor,
        String currency,
        String status,
        BigInteger payerOfflineBalanceAfterMinor,
        BigInteger payeeBalanceAfterMinor,
        BigInteger sweptToDepositMinor,
        String auditId,
        String confirmationEventId,
        String traceparent,
        boolean idempotentReplay,
        Instant reconciledAt
) {
    public CbdcOfflineReconciliationResult asReplay() {
        return new CbdcOfflineReconciliationResult(
                voucherId, executionId, payerWalletId, payeeWalletId, deviceId, counterNonce,
                amountMinor, currency, status, payerOfflineBalanceAfterMinor, payeeBalanceAfterMinor,
                sweptToDepositMinor, auditId, confirmationEventId, traceparent, true, reconciledAt
        );
    }
}
