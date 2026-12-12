package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

/**
 * Persisted immutable record of a reconciled offline Digital Dirham voucher (CB-06).
 */
public record CbdcOfflineReconciliationRecord(
        String voucherId,
        String executionId,
        String payerWalletId,
        String payeeWalletId,
        String deviceId,
        String idempotencyKey,
        long counterNonce,
        BigInteger amountMinor,
        BigInteger sweptToDepositMinor,
        String currency,
        String prevVoucherHash,
        String voucherHash,
        String signatureBase64,
        String status,
        String auditId,
        String confirmationEventId,
        String traceparent,
        String reqHash,
        String responseJson,
        Instant issuedAt,
        Instant reconciledAt
) {
}
