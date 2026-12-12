package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

/**
 * Immutable persisted record of a settled Digital Dirham merchant QR payment (CB-05 / ELMS-24).
 */
public record CbdcMerchantQrPayment(
        String paymentId,
        String executionId,
        String qrId,
        String merchantId,
        String sourceWalletId,
        String merchantWalletId,
        String idempotencyKey,
        CbdcMerchantQrCode.Channel channel,
        CbdcMerchantQrCode.QrType qrType,
        BigInteger amountMinor,
        BigInteger sweptToDepositMinor,
        String currency,
        String status,
        String auditId,
        String confirmationEventId,
        String traceparent,
        String reqHash,
        String responseJson,
        Instant occurredAt
) {
}
