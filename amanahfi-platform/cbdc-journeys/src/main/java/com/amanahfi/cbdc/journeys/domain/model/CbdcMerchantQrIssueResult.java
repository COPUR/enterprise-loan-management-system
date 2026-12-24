package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

/**
 * Application result for issued or queried unified merchant QR codes.
 */
public record CbdcMerchantQrIssueResult(
        String qrId,
        String merchantWalletId,
        String merchantId,
        CbdcMerchantQrCode.Channel channel,
        CbdcMerchantQrCode.QrType qrType,
        BigInteger amountMinor,
        String currency,
        String qrPayload,
        CbdcMerchantQrCode.Status status,
        Instant createdAt,
        Instant expiresAt,
        boolean idempotentReplay
) {
    public static CbdcMerchantQrIssueResult from(CbdcMerchantQrCode qr, boolean replay) {
        return new CbdcMerchantQrIssueResult(
                qr.getQrId(),
                qr.getMerchantWalletId(),
                qr.getMerchantId(),
                qr.getChannel(),
                qr.getQrType(),
                qr.getAmountMinor(),
                qr.getCurrency(),
                qr.getQrPayload(),
                qr.getStatus(),
                qr.getCreatedAt(),
                qr.getExpiresAt(),
                replay
        );
    }

    public CbdcMerchantQrIssueResult asReplay() {
        return new CbdcMerchantQrIssueResult(
                qrId, merchantWalletId, merchantId, channel, qrType,
                amountMinor, currency, qrPayload, status, createdAt, expiresAt, true
        );
    }
}
