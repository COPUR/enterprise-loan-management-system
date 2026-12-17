package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

/**
 * Application result returned for newly settled or idempotently replayed merchant QR payments.
 */
public record CbdcMerchantQrPaymentResult(
        String paymentId,
        String executionId,
        String qrId,
        String merchantId,
        String sourceWalletId,
        String merchantWalletId,
        CbdcMerchantQrCode.Channel channel,
        CbdcMerchantQrCode.QrType qrType,
        BigInteger amountMinor,
        String currency,
        String status,
        BigInteger consumerBalanceAfterMinor,
        BigInteger merchantBalanceAfterMinor,
        BigInteger sweptToDepositMinor,
        String auditId,
        String confirmationEventId,
        String traceparent,
        boolean idempotentReplay,
        Instant occurredAt
) {
    public CbdcMerchantQrPaymentResult asReplay() {
        return new CbdcMerchantQrPaymentResult(
                paymentId,
                executionId,
                qrId,
                merchantId,
                sourceWalletId,
                merchantWalletId,
                channel,
                qrType,
                amountMinor,
                currency,
                status,
                consumerBalanceAfterMinor,
                merchantBalanceAfterMinor,
                sweptToDepositMinor,
                auditId,
                confirmationEventId,
                traceparent,
                true,
                occurredAt
        );
    }
}
