package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

public record CbdcTokenisedAssetDvpResult(
        String dvpOrderId,
        String executionId,
        String buyerWalletId,
        String sellerWalletId,
        String assetRegistryId,
        String assetId,
        BigInteger assetQuantityUnits,
        BigInteger cashAmountMinor,
        BigInteger sweptToDepositMinor,
        BigInteger buyerBalanceAfterMinor,
        BigInteger sellerBalanceAfterMinor,
        String currency,
        String custodyTxRef,
        boolean dryRun,
        String status,
        String auditId,
        String eventId,
        String traceparent,
        boolean idempotentReplay,
        Instant occurredAt
) {
    public CbdcTokenisedAssetDvpResult asReplay() {
        return new CbdcTokenisedAssetDvpResult(
                dvpOrderId, executionId, buyerWalletId, sellerWalletId, assetRegistryId, assetId,
                assetQuantityUnits, cashAmountMinor, sweptToDepositMinor, buyerBalanceAfterMinor,
                sellerBalanceAfterMinor, currency, custodyTxRef, dryRun, status, auditId,
                eventId, traceparent, true, occurredAt
        );
    }
}
