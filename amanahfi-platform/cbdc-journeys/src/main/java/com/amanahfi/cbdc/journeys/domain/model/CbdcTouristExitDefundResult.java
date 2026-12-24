package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

public record CbdcTouristExitDefundResult(
        String walletId,
        String status,
        BigInteger defundedMinor,
        BigInteger balanceAfterMinor,
        String currency,
        String redemptionAccountRef,
        String auditId,
        String eventId,
        String traceparent,
        boolean idempotentReplay,
        Instant occurredAt
) {
    public CbdcTouristExitDefundResult asReplay() {
        return new CbdcTouristExitDefundResult(
                walletId, status, defundedMinor, balanceAfterMinor, currency,
                redemptionAccountRef, auditId, eventId, traceparent, true, occurredAt
        );
    }
}
