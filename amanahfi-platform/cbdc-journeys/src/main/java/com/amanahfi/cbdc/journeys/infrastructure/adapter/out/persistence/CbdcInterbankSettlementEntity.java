package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcInterbankSettlement;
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
        name = "cbdc_interbank_settlements",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uq_cbdc_cebm_sender_idem",
                        columnNames = {"sender_wallet_id", "idempotency_key"}
                )
        }
)
public class CbdcInterbankSettlementEntity {

    @Id
    @Column(name = "settlement_id", length = 128)
    private String settlementId;

    @Column(name = "execution_id", nullable = false, length = 128)
    private String executionId;

    @Column(name = "sender_wallet_id", nullable = false, length = 128)
    private String senderWalletId;

    @Column(name = "sender_lfi_code", nullable = false, length = 32)
    private String senderLfiCode;

    @Column(name = "receiver_wallet_id", nullable = false, length = 128)
    private String receiverWalletId;

    @Column(name = "receiver_lfi_code", nullable = false, length = 32)
    private String receiverLfiCode;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "settlement_window", nullable = false, length = 32)
    private CbdcInterbankSettlement.SettlementWindow settlementWindow;

    @Column(name = "amount_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger amountMinor;

    @Column(name = "swept_to_deposit_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger sweptToDepositMinor;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private CbdcInterbankSettlement.Status status;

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

    @Column(name = "settled_at", nullable = false)
    private Instant settledAt;

    public static CbdcInterbankSettlementEntity fromDomain(CbdcInterbankSettlement s) {
        CbdcInterbankSettlementEntity e = new CbdcInterbankSettlementEntity();
        e.settlementId = s.settlementId();
        e.executionId = s.executionId();
        e.senderWalletId = s.senderWalletId();
        e.senderLfiCode = s.senderLfiCode();
        e.receiverWalletId = s.receiverWalletId();
        e.receiverLfiCode = s.receiverLfiCode();
        e.idempotencyKey = s.idempotencyKey();
        e.settlementWindow = s.settlementWindow();
        e.amountMinor = s.amountMinor();
        e.sweptToDepositMinor = s.sweptToDepositMinor();
        e.currency = s.currency();
        e.status = s.status();
        e.auditId = s.auditId();
        e.eventId = s.eventId();
        e.traceparent = s.traceparent();
        e.reqHash = s.reqHash();
        e.responseJson = s.responseJson();
        e.settledAt = s.settledAt();
        return e;
    }

    public CbdcInterbankSettlement toDomain() {
        return new CbdcInterbankSettlement(
                settlementId, executionId, senderWalletId, senderLfiCode,
                receiverWalletId, receiverLfiCode, amountMinor, sweptToDepositMinor,
                currency, settlementWindow, status, idempotencyKey,
                auditId, eventId, traceparent, reqHash, responseJson, settledAt
        );
    }
}
