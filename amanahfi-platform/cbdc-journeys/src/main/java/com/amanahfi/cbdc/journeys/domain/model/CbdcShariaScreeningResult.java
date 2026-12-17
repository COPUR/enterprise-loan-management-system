package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

public record CbdcShariaScreeningResult(
        String screeningId,
        String executionId,
        String senderWalletId,
        String receiverWalletId,
        String mcc,
        String purposeCode,
        String shariaBoardRuleId,
        CbdcShariaScreening.Decision decision,
        BigInteger amountMinor,
        BigInteger sweptToDepositMinor,
        BigInteger senderBalanceAfterMinor,
        BigInteger receiverBalanceAfterMinor,
        String currency,
        String auditId,
        String eventId,
        String traceparent,
        boolean idempotentReplay,
        Instant screenedAt
) {
    public CbdcShariaScreeningResult asReplay() {
        return new CbdcShariaScreeningResult(
                screeningId, executionId, senderWalletId, receiverWalletId,
                mcc, purposeCode, shariaBoardRuleId, decision,
                amountMinor, sweptToDepositMinor, senderBalanceAfterMinor, receiverBalanceAfterMinor,
                currency, auditId, eventId, traceparent, true, screenedAt
        );
    }
}
