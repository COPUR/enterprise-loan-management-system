package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

public record CbdcOfflineProvisionResult(
        String executionId,
        String walletId,
        BigInteger provisionedMinor,
        BigInteger onlineBalanceAfterMinor,
        BigInteger offlineBalanceAfterMinor,
        BigInteger offlineCapMinor,
        String currency,
        String auditId,
        String traceparent,
        boolean idempotentReplay,
        Instant occurredAt
) {
    public CbdcOfflineProvisionResult asReplay() {
        return new CbdcOfflineProvisionResult(
                executionId, walletId, provisionedMinor, onlineBalanceAfterMinor,
                offlineBalanceAfterMinor, offlineCapMinor, currency, auditId, traceparent, true, occurredAt
        );
    }
}
