package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

public record CbdcWalletFundingResult(
        String executionId,
        CbdcJourneyCode journeyCode,
        String status,
        String walletId,
        String depositAccountId,
        String mandateId,
        BigInteger debitedDepositMinor,
        BigInteger creditedWalletMinor,
        BigInteger walletBalanceAfterMinor,
        BigInteger depositBalanceAfterMinor,
        String currency,
        String auditId,
        String traceparent,
        boolean idempotentReplay,
        Instant occurredAt
) {
    public CbdcWalletFundingResult asReplay() {
        return new CbdcWalletFundingResult(
                executionId, journeyCode, status, walletId, depositAccountId, mandateId,
                debitedDepositMinor, creditedWalletMinor, walletBalanceAfterMinor,
                depositBalanceAfterMinor, currency, auditId, traceparent, true, occurredAt
        );
    }
}
