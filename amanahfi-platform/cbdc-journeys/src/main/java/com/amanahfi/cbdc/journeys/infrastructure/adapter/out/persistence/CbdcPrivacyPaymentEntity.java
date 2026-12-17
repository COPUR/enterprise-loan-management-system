package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcPrivacyPaymentRecord;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.math.BigInteger;
import java.time.Instant;

@Entity
@Table(
        name = "cbdc_privacy_payments",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uq_cbdc_priv_payer_idem",
                        columnNames = {"payer_wallet_id", "idempotency_key"}
                )
        }
)
public class CbdcPrivacyPaymentEntity {

    @Id
    @Column(name = "transfer_id", length = 128)
    private String transferId;

    @Column(name = "execution_id", nullable = false, length = 128)
    private String executionId;

    @Column(name = "payer_wallet_id", nullable = false, length = 128)
    private String payerWalletId;

    @Column(name = "payee_wallet_id", nullable = false, length = 128)
    private String payeeWalletId;

    @Column(name = "payer_alias", nullable = false, length = 64)
    private String payerAlias;

    @Column(name = "payee_alias", nullable = false, length = 64)
    private String payeeAlias;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "disclosure_level", nullable = false, length = 32)
    private CbdcPrivacyPaymentRecord.DisclosureLevel disclosureLevel;

    @Column(name = "identity_disclosed", nullable = false)
    private boolean identityDisclosed;

    @Column(name = "amount_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger amountMinor;

    @Column(name = "swept_to_deposit_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger sweptToDepositMinor;

    @Column(name = "small_value_threshold_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger smallValueThresholdMinor;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "audit_id", nullable = false, length = 128)
    private String auditId;

    @Column(name = "event_id", nullable = false, length = 64)
    private String eventId;

    @Column(name = "traceparent", nullable = false, length = 64)
    private String traceparent;

    @Column(name = "req_hash", nullable = false, length = 64)
    private String reqHash;

    @Column(name = "response_json", columnDefinition = "TEXT")
    private String responseJson;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    public static CbdcPrivacyPaymentEntity fromDomain(CbdcPrivacyPaymentRecord d) {
        CbdcPrivacyPaymentEntity e = new CbdcPrivacyPaymentEntity();
        e.transferId = d.transferId();
        e.executionId = d.executionId();
        e.payerWalletId = d.payerWalletId();
        e.payeeWalletId = d.payeeWalletId();
        e.payerAlias = d.payerAlias();
        e.payeeAlias = d.payeeAlias();
        e.idempotencyKey = d.idempotencyKey();
        e.disclosureLevel = d.disclosureLevel();
        e.identityDisclosed = d.identityDisclosed();
        e.amountMinor = d.amountMinor();
        e.sweptToDepositMinor = d.sweptToDepositMinor();
        e.smallValueThresholdMinor = d.smallValueThresholdMinor();
        e.currency = d.currency();
        e.auditId = d.auditId();
        e.eventId = d.eventId();
        e.traceparent = d.traceparent();
        e.reqHash = d.reqHash();
        e.responseJson = d.responseJson();
        e.occurredAt = d.occurredAt();
        return e;
    }

    public CbdcPrivacyPaymentRecord toDomain() {
        return new CbdcPrivacyPaymentRecord(
                transferId,
                executionId,
                payerWalletId,
                payeeWalletId,
                payerAlias,
                payeeAlias,
                idempotencyKey,
                disclosureLevel,
                identityDisclosed,
                amountMinor,
                sweptToDepositMinor,
                smallValueThresholdMinor,
                currency,
                auditId,
                eventId,
                traceparent,
                reqHash,
                responseJson,
                occurredAt
        );
    }
}
