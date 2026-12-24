package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcShariaScreening;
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
        name = "cbdc_sharia_screenings",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uq_cbdc_sharia_sender_idem",
                        columnNames = {"sender_wallet_id", "idempotency_key"}
                )
        }
)
public class CbdcShariaScreeningEntity {

    @Id
    @Column(name = "screening_id", length = 128)
    private String screeningId;

    @Column(name = "execution_id", nullable = false, length = 128)
    private String executionId;

    @Column(name = "sender_wallet_id", nullable = false, length = 128)
    private String senderWalletId;

    @Column(name = "receiver_wallet_id", nullable = false, length = 128)
    private String receiverWalletId;

    @Column(name = "mcc", nullable = false, length = 16)
    private String mcc;

    @Column(name = "purpose_code", nullable = false, length = 64)
    private String purposeCode;

    @Column(name = "sharia_board_rule_id", nullable = false, length = 64)
    private String shariaBoardRuleId;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision", nullable = false, length = 32)
    private CbdcShariaScreening.Decision decision;

    @Column(name = "amount_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger amountMinor;

    @Column(name = "swept_to_deposit_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger sweptToDepositMinor;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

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

    @Column(name = "screened_at", nullable = false)
    private Instant screenedAt;

    public static CbdcShariaScreeningEntity fromDomain(CbdcShariaScreening s) {
        CbdcShariaScreeningEntity e = new CbdcShariaScreeningEntity();
        e.screeningId = s.screeningId();
        e.executionId = s.executionId();
        e.senderWalletId = s.senderWalletId();
        e.receiverWalletId = s.receiverWalletId();
        e.mcc = s.mcc();
        e.purposeCode = s.purposeCode();
        e.shariaBoardRuleId = s.shariaBoardRuleId();
        e.decision = s.decision();
        e.amountMinor = s.amountMinor();
        e.sweptToDepositMinor = s.sweptToDepositMinor();
        e.currency = s.currency();
        e.idempotencyKey = s.idempotencyKey();
        e.auditId = s.auditId();
        e.eventId = s.eventId();
        e.traceparent = s.traceparent();
        e.reqHash = s.reqHash();
        e.responseJson = s.responseJson();
        e.screenedAt = s.screenedAt();
        return e;
    }

    public CbdcShariaScreening toDomain() {
        return new CbdcShariaScreening(
                screeningId, executionId, senderWalletId, receiverWalletId,
                mcc, purposeCode, shariaBoardRuleId, decision,
                amountMinor, sweptToDepositMinor, currency, idempotencyKey,
                auditId, eventId, traceparent, reqHash, responseJson, screenedAt
        );
    }
}
