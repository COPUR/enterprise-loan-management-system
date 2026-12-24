package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcMerchantQrCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigInteger;
import java.time.Instant;

@Entity
@Table(
        name = "cbdc_merchant_qr_codes",
        indexes = {
                @Index(name = "idx_cbdc_mqr_wallet_time", columnList = "merchant_wallet_id,created_at")
        }
)
public class CbdcMerchantQrCodeEntity {

    @Id
    @Column(name = "qr_id", length = 128)
    private String qrId;

    @Column(name = "merchant_wallet_id", nullable = false, length = 128)
    private String merchantWalletId;

    @Column(name = "merchant_id", nullable = false, length = 128)
    private String merchantId;

    @Column(name = "channel", nullable = false, length = 32)
    private String channel;

    @Column(name = "qr_type", nullable = false, length = 32)
    private String qrType;

    @Column(name = "amount_minor", precision = 38, scale = 0)
    private BigInteger amountMinor;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "qr_payload", nullable = false, columnDefinition = "TEXT")
    private String qrPayload;

    @Column(name = "status", nullable = false, length = 32)
    private String status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    public static CbdcMerchantQrCodeEntity fromDomain(CbdcMerchantQrCode d) {
        CbdcMerchantQrCodeEntity e = new CbdcMerchantQrCodeEntity();
        e.qrId = d.getQrId();
        e.merchantWalletId = d.getMerchantWalletId();
        e.merchantId = d.getMerchantId();
        e.channel = d.getChannel().name();
        e.qrType = d.getQrType().name();
        e.amountMinor = d.getAmountMinor();
        e.currency = d.getCurrency();
        e.qrPayload = d.getQrPayload();
        e.status = d.getStatus().name();
        e.createdAt = d.getCreatedAt();
        e.expiresAt = d.getExpiresAt();
        e.version = d.getVersion();
        return e;
    }

    public CbdcMerchantQrCode toDomain() {
        return new CbdcMerchantQrCode(
                qrId,
                merchantWalletId,
                merchantId,
                CbdcMerchantQrCode.Channel.valueOf(channel),
                CbdcMerchantQrCode.QrType.valueOf(qrType),
                amountMinor,
                currency,
                qrPayload,
                CbdcMerchantQrCode.Status.valueOf(status),
                createdAt,
                expiresAt,
                version
        );
    }
}
