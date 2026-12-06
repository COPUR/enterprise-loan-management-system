package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

public record CbdcIncomingTransfer(
        String transferId,
        String executionId,
        String targetWalletId,
        String senderRef,
        BigInteger amountMinor,
        BigInteger creditedWalletMinor,
        BigInteger sweptToDepositMinor,
        String currency,
        String status,
        String auditId,
        String traceparent,
        String requestHash,
        String responseJson,
        Instant occurredAt
) {
}
