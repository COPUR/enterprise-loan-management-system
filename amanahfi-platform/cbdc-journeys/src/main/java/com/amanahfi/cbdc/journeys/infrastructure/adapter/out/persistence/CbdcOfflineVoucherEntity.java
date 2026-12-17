package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcOfflineReconciliationRecord;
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
        name = "cbdc_offline_vouchers",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uq_cbdc_off_vch_payer_idem",
                        columnNames = {"payer_wallet_id", "idempotency_key"}
                ),
                @UniqueConstraint(
                        name = "uq_cbdc_off_vch_dev_nonce",
                        columnNames = {"device_id", "counter_nonce"}
                )
        },
        indexes = {
                @Index(name = "idx_cbdc_off_vch_payer_time", columnList = "payer_wallet_id,reconciled_at"),
                @Index(name = "idx_cbdc_off_vch_payee_time", columnList = "payee_wallet_id,reconciled_at")
        }
)
public class CbdcOfflineVoucherEntity implements Persistable<String> {

    @Transient
    private boolean newRecord = true;

    @Override
    public String getId() {
        return voucherId;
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
    @Column(name = "voucher_id", length = 128)
    private String voucherId;

    @Column(name = "execution_id", nullable = false, length = 128)
    private String executionId;

    @Column(name = "payer_wallet_id", nullable = false, length = 128)
    private String payerWalletId;

    @Column(name = "payee_wallet_id", nullable = false, length = 128)
    private String payeeWalletId;

    @Column(name = "device_id", nullable = false, length = 128)
    private String deviceId;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    @Column(name = "counter_nonce", nullable = false)
    private long counterNonce;

    @Column(name = "amount_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger amountMinor;

    @Column(name = "swept_to_deposit_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger sweptToDepositMinor;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "prev_voucher_hash", nullable = false, length = 64)
    private String prevVoucherHash;

    @Column(name = "voucher_hash", nullable = false, length = 64)
    private String voucherHash;

    @Column(name = "signature_b64", nullable = false, columnDefinition = "TEXT")
    private String signatureBase64;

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

    @Column(name = "issued_at", nullable = false)
    private Instant issuedAt;

    @Column(name = "reconciled_at", nullable = false)
    private Instant reconciledAt;

    public static CbdcOfflineVoucherEntity fromDomain(CbdcOfflineReconciliationRecord d) {
        CbdcOfflineVoucherEntity e = new CbdcOfflineVoucherEntity();
        e.voucherId = d.voucherId();
        e.executionId = d.executionId();
        e.payerWalletId = d.payerWalletId();
        e.payeeWalletId = d.payeeWalletId();
        e.deviceId = d.deviceId();
        e.idempotencyKey = d.idempotencyKey();
        e.counterNonce = d.counterNonce();
        e.amountMinor = d.amountMinor();
        e.sweptToDepositMinor = d.sweptToDepositMinor();
        e.currency = d.currency();
        e.prevVoucherHash = d.prevVoucherHash();
        e.voucherHash = d.voucherHash();
        e.signatureBase64 = d.signatureBase64();
        e.status = d.status();
        e.auditId = d.auditId();
        e.confirmationEventId = d.confirmationEventId();
        e.traceparent = d.traceparent();
        e.reqHash = d.reqHash();
        e.responseJson = d.responseJson();
        e.issuedAt = d.issuedAt();
        e.reconciledAt = d.reconciledAt();
        return e;
    }

    public CbdcOfflineReconciliationRecord toDomain() {
        return new CbdcOfflineReconciliationRecord(
                voucherId,
                executionId,
                payerWalletId,
                payeeWalletId,
                deviceId,
                idempotencyKey,
                counterNonce,
                amountMinor,
                sweptToDepositMinor,
                currency,
                prevVoucherHash,
                voucherHash,
                signatureBase64,
                status,
                auditId,
                confirmationEventId,
                traceparent,
                reqHash,
                responseJson,
                issuedAt,
                reconciledAt
        );
    }
}
