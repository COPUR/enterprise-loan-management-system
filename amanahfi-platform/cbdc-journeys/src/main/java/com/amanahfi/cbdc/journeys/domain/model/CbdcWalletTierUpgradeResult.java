package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

/** Outcome of an idempotent KYC-verified wallet tier upgrade. */
public record CbdcWalletTierUpgradeResult(
        String walletId,
        CbdcWalletTier previousTier,
        CbdcWalletTier tier,
        BigInteger maxHoldingMinor,
        BigInteger perTxCapMinor,
        BigInteger dailyCapMinor,
        BigInteger offlineCapMinor,
        String auditId,
        String traceparent,
        boolean idempotentReplay,
        Instant occurredAt
) {
    public CbdcWalletTierUpgradeResult asReplay() {
        return new CbdcWalletTierUpgradeResult(
                walletId, previousTier, tier, maxHoldingMinor, perTxCapMinor, dailyCapMinor, offlineCapMinor,
                auditId, traceparent, true, occurredAt
        );
    }
}
