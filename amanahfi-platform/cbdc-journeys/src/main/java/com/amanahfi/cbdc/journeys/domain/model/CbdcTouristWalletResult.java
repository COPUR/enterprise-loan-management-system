package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

public record CbdcTouristWalletResult(
        String walletId,
        String ownerSubject,
        String lfiCode,
        String passportCountry,
        String passportHash,
        CbdcWalletTier tier,
        String residencyStatus,
        CbdcTouristWallet.Status status,
        BigInteger balanceMinor,
        String currency,
        BigInteger maxHoldingMinor,
        BigInteger dailyCapMinor,
        Instant exitExpiresAt,
        BigInteger defundedMinor,
        String auditId,
        String eventId,
        String traceparent,
        boolean idempotentReplay,
        Instant occurredAt
) {
    public CbdcTouristWalletResult asReplay() {
        return new CbdcTouristWalletResult(
                walletId, ownerSubject, lfiCode, passportCountry, passportHash, tier,
                residencyStatus, status, balanceMinor, currency, maxHoldingMinor, dailyCapMinor,
                exitExpiresAt, defundedMinor, auditId, eventId, traceparent, true, occurredAt
        );
    }
}
