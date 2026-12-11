package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

/**
 * Immutable persisted record of a settled Digital Dirham person-to-person wallet transfer.
 */
public record CbdcP2pTransfer(
        String transferId,
        String executionId,
        String senderWalletId,
        String recipientWalletId,
        String idempotencyKey,
        BigInteger amountMinor,
        String currency,
        String status,
        String confirmationEventId,
        String auditId,
        String traceparent,
        String reqHash,
        String responseJson,
        Instant occurredAt
) {
}
