package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcMerchantQrCode;
import com.amanahfi.cbdc.journeys.domain.model.CbdcMerchantQrPayment;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import jakarta.persistence.UniqueConstraint;
import org.springframework.data.domain.Persistable;

import java.math.BigInteger;
import java.time.Instant;

@Entity
@Table(
        name = "cbdc_merchant_qr_payments",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uq_cbdc_mqr_pay_source_idem",
                        columnNames = {"source_wallet_id", "idempotency_key"}
                )
        },
        indexes = {
                @Index(name = "idx_cbdc_mqr_pay_qr_time", columnList = "qr_id,occurred_at"),
                @Index(name = "idx_cbdc_mqr_pay_merchant_time", columnList = "merchant_wallet_id,occurred_at")
        }
)
public class CbdcMerchantQrPaymentEntity implements Persistable<String> {

    @Transient
    private boolean newRecord = true;

    @Override
    public String getId() {
        return paymentId;
    }

    @Override
    public boolean isNew() {
        return newRecord;
    }

    @PostLoad
    @PostPersist
    void markPersisted() {
        newRecord = false;
    }

    @Id
    @Column(name = "payment_id", length = 128)
    private String paymentId;

    @Column(name = "execution_id", nullable = false, length = 128)
    private String executionId;

    @Column(name = "qr_id", nullable = false, length = 128)
    private String qrId;

    @Column(name = "merchant_id", nullable = false, length = 128)
    private String merchantId;

    @Column(name = "source_wallet_id", nullable = false, length = 128)
    private String sourceWalletId;

    @Column(name = "merchant_wallet_id", nullable = false, length = 128)
    private String merchantWalletId;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    @Column(name = "channel", nullable = false, length = 32)
    private String channel;

    @Column(name = "qr_type", nullable = false, length = 32)
    private String qrType;

    @Column(name = "amount_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger amountMinor;

    @Column(name = "swept_to_deposit_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger sweptToDepositMinor;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "status", nullable = false, length = 32)
    private String status;

    @Column(name = "audit_id", nullable = false, length = 128)
    private String auditId;

    @Column(name = "confirmation_event_id", nullable = false, length = 64)
    private String confirmationEventId;

    @Column(name = "traceparent", nullable = false, length = 64)
    private String traceparent;

    @Column(name = "req_hash", nullable = false, length = 64)
    private String reqHash;

    @Column(name = "response_json", columnDefinition = "TEXT")
    private String responseJson;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    public static CbdcMerchantQrPaymentEntity fromDomain(CbdcMerchantQrPayment d) {
        CbdcMerchantQrPaymentEntity e = new CbdcMerchantQrPaymentEntity();
        e.paymentId = d.paymentId();
        e.executionId = d.executionId();
        e.qrId = d.qrId();
        e.merchantId = d.merchantId();
        e.sourceWalletId = d.sourceWalletId();
        e.merchantWalletId = d.merchantWalletId();
        e.idempotencyKey = d.idempotencyKey();
        e.channel = d.channel().name();
        e.qrType = d.qrType().name();
        e.amountMinor = d.amountMinor();
        e.sweptToDepositMinor = d.sweptToDepositMinor();
        e.currency = d.currency();
        e.status = d.status();
        e.auditId = d.auditId();
        e.confirmationEventId = d.confirmationEventId();
        e.traceparent = d.traceparent();
        e.reqHash = d.reqHash();
        e.responseJson = d.responseJson();
        e.occurredAt = d.occurredAt();
        return e;
    }

    public CbdcMerchantQrPayment toDomain() {
        return new CbdcMerchantQrPayment(
                paymentId,
                executionId,
                qrId,
                merchantId,
                sourceWalletId,
                merchantWalletId,
                idempotencyKey,
                CbdcMerchantQrCode.Channel.valueOf(channel),
                CbdcMerchantQrCode.QrType.valueOf(qrType),
                amountMinor,
                sweptToDepositMinor,
                currency,
                status,
                auditId,
                confirmationEventId,
                traceparent,
                reqHash,
                responseJson,
                occurredAt
        );
    }
}
