package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcMbridgePvpSettlement;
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
        name = "cbdc_mbridge_pvp_settlements",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uq_cbdc_pvp_source_idem",
                        columnNames = {"source_wallet_id", "idempotency_key"}
                )
        },
        indexes = {
                @Index(name = "idx_cbdc_pvp_source_time", columnList = "source_wallet_id,occurred_at")
        }
)
public class CbdcMbridgePvpSettlementEntity implements Persistable<String> {

    @Transient
    private boolean newRecord = true;

    @Override
    public String getId() {
        return settlementId;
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
    @Column(name = "settlement_id", length = 128)
    private String settlementId;

    @Column(name = "execution_id", nullable = false, length = 128)
    private String executionId;

    @Column(name = "quote_id", nullable = false, unique = true, length = 128)
    private String quoteId;

    @Column(name = "source_wallet_id", nullable = false, length = 128)
    private String sourceWalletId;

    @Column(name = "target_participant_id", nullable = false, length = 128)
    private String targetParticipantId;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    @Column(name = "corridor", nullable = false, length = 32)
    private String corridor;

    @Column(name = "source_currency", nullable = false, length = 3)
    private String sourceCurrency;

    @Column(name = "target_currency", nullable = false, length = 3)
    private String targetCurrency;

    @Column(name = "aed_leg_debited_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger aedLegDebitedMinor;

    @Column(name = "fx_rate_bps", nullable = false)
    private long fxRateBps;

    @Column(name = "target_amount_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger targetAmountMinor;

    @Column(name = "mbridge_tx_ref", nullable = false, length = 128)
    private String mbridgeTxRef;

    @Column(name = "dry_run", nullable = false)
    private boolean dryRun;

    @Column(name = "status", nullable = false, length = 32)
    private String status;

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

    public static CbdcMbridgePvpSettlementEntity fromDomain(CbdcMbridgePvpSettlement d) {
        CbdcMbridgePvpSettlementEntity e = new CbdcMbridgePvpSettlementEntity();
        e.settlementId = d.settlementId();
        e.executionId = d.executionId();
        e.quoteId = d.quoteId();
        e.sourceWalletId = d.sourceWalletId();
        e.targetParticipantId = d.targetParticipantId();
        e.idempotencyKey = d.idempotencyKey();
        e.corridor = d.corridor();
        e.sourceCurrency = d.sourceCurrency();
        e.targetCurrency = d.targetCurrency();
        e.aedLegDebitedMinor = d.aedLegDebitedMinor();
        e.fxRateBps = d.fxRateBps();
        e.targetAmountMinor = d.targetAmountMinor();
        e.mbridgeTxRef = d.mbridgeTxRef();
        e.dryRun = d.dryRun();
        e.status = d.status();
        e.auditId = d.auditId();
        e.eventId = d.eventId();
        e.traceparent = d.traceparent();
        e.reqHash = d.reqHash();
        e.responseJson = d.responseJson();
        e.occurredAt = d.occurredAt();
        return e;
    }

    public CbdcMbridgePvpSettlement toDomain() {
        return new CbdcMbridgePvpSettlement(
                settlementId,
                executionId,
                quoteId,
                sourceWalletId,
                targetParticipantId,
                idempotencyKey,
                corridor,
                sourceCurrency,
                targetCurrency,
                aedLegDebitedMinor,
                fxRateBps,
                targetAmountMinor,
                mbridgeTxRef,
                dryRun,
                status,
                auditId,
                eventId,
                traceparent,
                reqHash,
                responseJson,
                occurredAt
        );
    }
}
