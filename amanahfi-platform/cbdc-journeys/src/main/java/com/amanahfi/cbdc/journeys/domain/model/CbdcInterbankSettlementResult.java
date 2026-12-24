package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

public record CbdcInterbankSettlementResult(
        String settlementId,
        String executionId,
        String senderWalletId,
        String senderLfiCode,
        String receiverWalletId,
        String receiverLfiCode,
        CbdcInterbankSettlement.SettlementWindow settlementWindow,
        CbdcInterbankSettlement.Status status,
        BigInteger amountMinor,
        BigInteger sweptToDepositMinor,
        BigInteger senderBalanceAfterMinor,
        BigInteger receiverBalanceAfterMinor,
        String currency,
        String auditId,
        String eventId,
        String traceparent,
        boolean idempotentReplay,
        Instant settledAt
) {
    public CbdcInterbankSettlementResult asReplay() {
        return new CbdcInterbankSettlementResult(
                settlementId, executionId, senderWalletId, senderLfiCode,
                receiverWalletId, receiverLfiCode, settlementWindow, status,
                amountMinor, sweptToDepositMinor, senderBalanceAfterMinor, receiverBalanceAfterMinor,
                currency, auditId, eventId, traceparent, true, settledAt
        );
    }
}
