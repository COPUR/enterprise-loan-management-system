package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

public record CbdcMbridgeFxQuoteResult(
        String quoteId,
        String walletId,
        String corridor,
        String sourceCurrency,
        String targetCurrency,
        BigInteger sourceAmountMinor,
        long fxRateBps,
        BigInteger targetAmountMinor,
        CbdcMbridgeFxQuote.Status status,
        Instant createdAt,
        Instant expiresAt,
        boolean idempotentReplay
) {
    public static CbdcMbridgeFxQuoteResult from(CbdcMbridgeFxQuote q, boolean replay) {
        return new CbdcMbridgeFxQuoteResult(
                q.getQuoteId(),
                q.getWalletId(),
                q.getCorridor(),
                q.getSourceCurrency(),
                q.getTargetCurrency(),
                q.getSourceAmountMinor(),
                q.getFxRateBps(),
                q.getTargetAmountMinor(),
                q.getStatus(),
                q.getCreatedAt(),
                q.getExpiresAt(),
                replay
        );
    }

    public CbdcMbridgeFxQuoteResult asReplay() {
        return new CbdcMbridgeFxQuoteResult(
                quoteId, walletId, corridor, sourceCurrency, targetCurrency,
                sourceAmountMinor, fxRateBps, targetAmountMinor, status,
                createdAt, expiresAt, true
        );
    }
}
