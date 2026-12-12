package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

public record CbdcTokenisedDepositConversionResult(
        String conversionId,
        String executionId,
        String tokenAccountId,
        String walletId,
        String issuerBankCode,
        CbdcTokenisedDepositDirection direction,
        String currency,
        BigInteger amountMinor,
        BigInteger sweptToDepositMinor,
        BigInteger cbdcBalanceAfterMinor,
        BigInteger tokenisedBalanceAfterMinor,
        String status,
        String auditId,
        String eventId,
        String traceparent,
        boolean idempotentReplay,
        Instant occurredAt
) {
    public CbdcTokenisedDepositConversionResult asReplay() {
        return new CbdcTokenisedDepositConversionResult(
                conversionId, executionId, tokenAccountId, walletId, issuerBankCode, direction,
                currency, amountMinor, sweptToDepositMinor, cbdcBalanceAfterMinor,
                tokenisedBalanceAfterMinor, status, auditId, eventId, traceparent, true, occurredAt
        );
    }
}
