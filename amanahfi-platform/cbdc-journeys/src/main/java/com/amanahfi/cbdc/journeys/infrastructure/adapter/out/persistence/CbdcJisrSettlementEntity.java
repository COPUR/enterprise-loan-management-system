package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJisrSettlement;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import jakarta.persistence.Version;
import org.springframework.data.domain.Persistable;

import java.math.BigInteger;
import java.time.Instant;
import java.util.List;

@Entity
@Table(name = "cbdc_jisr_settlements")
public class CbdcJisrSettlementEntity implements Persistable<String> {

    @Transient
    private boolean isNewEntity = false;

    @Id
    @Column(name = "settlement_id", length = 128)
    private String settlementId;

    @Column(name = "execution_id", nullable = false, length = 128)
    private String executionId;

    @Column(name = "corridor_id", nullable = false, length = 32)
    private String corridorId;

    @Column(name = "source_wallet_id", nullable = false, length = 128)
    private String sourceWalletId;

    @Column(name = "counterparty_cb_code", nullable = false, length = 32)
    private String counterpartyCbCode;

    @Column(name = "counterparty_wallet_ref", nullable = false, length = 128)
    private String counterpartyWalletRef;

    @Column(name = "source_currency", nullable = false, length = 3)
    private String sourceCurrency;

    @Column(name = "target_currency", nullable = false, length = 3)
    private String targetCurrency;

    @Column(name = "source_amount_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger sourceAmountMinor;

    @Column(name = "fx_rate_bps", nullable = false)
    private long fxRateBps;

    @Column(name = "target_amount_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger targetAmountMinor;

    @Column(name = "jisr_tx_ref", length = 128)
    private String jisrTxRef;

    @Column(name = "dry_run", nullable = false)
    private boolean dryRun;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private CbdcJisrSettlement.Status status;

    @Column(name = "initiated_by", nullable = false, length = 128)
    private String initiatedBy;

    @Column(name = "hitl_challenge_id", length = 128)
    private String hitlChallengeId;

    @Column(name = "compliance_hold_reason", length = 256)
    private String complianceHoldReason;

    @Column(name = "compliance_decided_by", length = 128)
    private String complianceDecidedBy;

    @Column(name = "compliance_decided_at")
    private Instant complianceDecidedAt;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    @Column(name = "req_hash", nullable = false, length = 64)
    private String reqHash;

    @Column(name = "audit_id", nullable = false, length = 128)
    private String auditId;

    @Column(name = "event_id", nullable = false, length = 64)
    private String eventId;

    @Column(name = "traceparent", nullable = false, length = 64)
    private String traceparent;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "settled_at")
    private Instant settledAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected CbdcJisrSettlementEntity() {
    }

    public static CbdcJisrSettlementEntity fromDomain(CbdcJisrSettlement s, boolean isNew) {
        CbdcJisrSettlementEntity row = new CbdcJisrSettlementEntity();
        row.isNewEntity = isNew;
        row.settlementId = s.settlementId();
        row.executionId = s.executionId();
        row.corridorId = s.corridorId();
        row.sourceWalletId = s.sourceWalletId();
        row.counterpartyCbCode = s.counterpartyCbCode();
        row.counterpartyWalletRef = s.counterpartyWalletRef();
        row.sourceCurrency = s.sourceCurrency();
        row.targetCurrency = s.targetCurrency();
        row.sourceAmountMinor = s.sourceAmountMinor();
        row.fxRateBps = s.fxRateBps();
        row.targetAmountMinor = s.targetAmountMinor();
        row.jisrTxRef = s.jisrTxRef();
        row.dryRun = s.dryRun();
        row.status = s.status();
        row.initiatedBy = s.initiatedBy();
        row.hitlChallengeId = s.hitlChallengeId();
        row.complianceHoldReason = s.complianceHoldReason();
        row.complianceDecidedBy = s.complianceDecidedBy();
        row.complianceDecidedAt = s.complianceDecidedAt();
        row.idempotencyKey = s.idempotencyKey();
        row.reqHash = s.reqHash();
        row.auditId = s.auditId();
        row.eventId = s.eventId();
        row.traceparent = s.traceparent();
        row.createdAt = s.createdAt();
        row.settledAt = s.settledAt();
        return row;
    }

    public void applyUpdate(CbdcJisrSettlement s) {
        this.jisrTxRef = s.jisrTxRef();
        this.dryRun = s.dryRun();
        this.status = s.status();
        this.complianceHoldReason = s.complianceHoldReason();
        this.complianceDecidedBy = s.complianceDecidedBy();
        this.complianceDecidedAt = s.complianceDecidedAt();
        this.auditId = s.auditId();
        this.eventId = s.eventId();
        this.traceparent = s.traceparent();
        this.settledAt = s.settledAt();
    }

    public CbdcJisrSettlement toDomain(List<CbdcJisrSettlement.Leg> legs) {
        return new CbdcJisrSettlement(
                settlementId, executionId, corridorId, sourceWalletId, counterpartyCbCode, counterpartyWalletRef,
                sourceCurrency, targetCurrency, sourceAmountMinor, fxRateBps, targetAmountMinor, jisrTxRef, dryRun,
                status, initiatedBy, hitlChallengeId, complianceHoldReason, complianceDecidedBy, complianceDecidedAt,
                idempotencyKey, reqHash, auditId, eventId, traceparent, createdAt, settledAt, legs
        );
    }

    public String getSettlementId() {
        return settlementId;
    }

    @Override
    public String getId() {
        return settlementId;
    }

    @Override
    public boolean isNew() {
        return isNewEntity;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNewEntity = false;
    }
}
