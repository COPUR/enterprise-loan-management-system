package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

public record CbdcTokenisedDepositTransfer(
        String conversionId,
        String executionId,
        String tokenAccountId,
        String walletId,
        String issuerBankCode,
        CbdcTokenisedDepositDirection direction,
        String idempotencyKey,
        String currency,
        BigInteger amountMinor,
        BigInteger sweptToDepositMinor,
        String auditId,
        String eventId,
        String traceparent,
        String reqHash,
        String responseJson,
        Instant occurredAt
) {
}
