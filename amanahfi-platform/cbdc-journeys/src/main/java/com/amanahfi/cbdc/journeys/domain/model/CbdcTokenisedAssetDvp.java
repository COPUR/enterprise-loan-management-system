package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

public record CbdcTokenisedAssetDvp(
        String dvpOrderId,
        String executionId,
        String buyerWalletId,
        String sellerWalletId,
        String idempotencyKey,
        String assetRegistryId,
        String assetId,
        BigInteger assetQuantityUnits,
        BigInteger cashAmountMinor,
        BigInteger sweptToDepositMinor,
        String currency,
        String custodyTxRef,
        boolean dryRun,
        String status,
        String auditId,
        String eventId,
        String traceparent,
        String reqHash,
        String responseJson,
        Instant occurredAt
) {
    public static void validateOrderInputs(
            String dvpOrderId,
            String buyerWalletId,
            String sellerWalletId,
            String assetRegistryId,
            String assetId,
            BigInteger assetQuantityUnits,
            BigInteger cashAmountMinor,
            String currency
    ) {
        if (dvpOrderId == null || dvpOrderId.isBlank() || dvpOrderId.trim().length() > 128
                || buyerWalletId == null || buyerWalletId.isBlank() || buyerWalletId.trim().length() > 128
                || sellerWalletId == null || sellerWalletId.isBlank() || sellerWalletId.trim().length() > 128
                || assetRegistryId == null || assetRegistryId.isBlank() || assetRegistryId.trim().length() > 64
                || assetId == null || assetId.isBlank() || assetId.trim().length() > 128
                || currency == null || currency.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request",
                    "dvpOrderId, buyerWalletId, sellerWalletId, assetRegistryId, assetId, and currency are required");
        }
        if (buyerWalletId.trim().equals(sellerWalletId.trim())) {
            throw new CbdcJourneyException(400, "same_wallet_not_allowed",
                    "buyerWalletId and sellerWalletId must be distinct for atomic DvP");
        }
        if (assetQuantityUnits == null || assetQuantityUnits.compareTo(BigInteger.ZERO) <= 0
                || cashAmountMinor == null || cashAmountMinor.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcJourneyException(400, "invalid_amount",
                    "assetQuantityUnits and cashAmountMinor must be positive");
        }
    }
}
