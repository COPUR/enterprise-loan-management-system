package com.amanahfi.cbdc.journeys.jisrkz.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.jisrkz.domain.model.CbdcJisrKazakhstanControlState;
import com.amanahfi.cbdc.journeys.jisrkz.domain.model.CbdcJisrKazakhstanSettlement;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import org.springframework.data.domain.Persistable;

import java.math.BigInteger;
import java.time.Instant;

@Entity
@Table(
        name = "cbdc_jisr_kz_settlements",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_cbdc_jisr_kz_corridor_idem", columnNames = {"corridor_id", "idempotency_key"})
        },
        indexes = {
                @Index(name = "idx_cbdc_jisr_kz_corridor_cursor", columnList = "corridor_id,created_at,settlement_id"),
                @Index(name = "idx_cbdc_jisr_kz_state_time", columnList = "control_state,created_at")
        }
)
public class CbdcJisrKazakhstanSettlementEntity implements Persistable<String> {

    @Id
    @Column(name = "settlement_id", length = 128)
    private String settlementId;

    @Column(name = "execution_id", nullable = false, length = 128)
    private String executionId;

    @Column(name = "corridor_id", nullable = false, length = 32)
    private String corridorId;

    @Column(name = "lead_participant_cb_code", nullable = false, length = 32)
    private String leadParticipantCbCode;

    @Column(name = "participant_bank_code", nullable = false, length = 64)
    private String participantBankCode;

    @Column(name = "source_wallet_id", nullable = false, length = 128)
    private String sourceWalletId;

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

    @Column(name = "governance_status", nullable = false, length = 48)
    private String governanceStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "control_state", nullable = false, length = 24)
    private CbdcJisrKazakhstanControlState controlState;

    @Column(name = "dry_run", nullable = false)
    private boolean dryRun;

    @Column(name = "jisr_gateway_ref", length = 128)
    private String jisrGatewayRef;

    @Column(name = "initiated_by", nullable = false, length = 128)
    private String initiatedBy;

    @Column(name = "hold_reason", length = 256)
    private String holdReason;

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

    @Column(name = "booked_at")
    private Instant bookedAt;

    @Column(name = "settled_at")
    private Instant settledAt;

    @Column(name = "reversed_at")
    private Instant reversedAt;

    @Version
    @Column(name = "version")
    private Long version;

    @Transient
    private boolean forceInsert;

    protected CbdcJisrKazakhstanSettlementEntity() {
    }

    @Override
    public String getId() {
        return settlementId;
    }

    @Override
    public boolean isNew() {
        return forceInsert || version == null;
    }

    public void applyStateFromDomain(CbdcJisrKazakhstanSettlement s) {
        this.governanceStatus = s.governanceStatus();
        this.controlState = s.controlState();
        this.dryRun = s.dryRun();
        this.jisrGatewayRef = s.jisrGatewayRef();
        this.holdReason = s.holdReason();
        this.complianceDecidedBy = s.complianceDecidedBy();
        this.complianceDecidedAt = s.complianceDecidedAt();
        this.auditId = s.auditId();
        this.eventId = s.eventId();
        this.bookedAt = s.bookedAt();
        this.settledAt = s.settledAt();
        this.reversedAt = s.reversedAt();
    }

    public static CbdcJisrKazakhstanSettlementEntity fromDomain(CbdcJisrKazakhstanSettlement s) {
        CbdcJisrKazakhstanSettlementEntity e = new CbdcJisrKazakhstanSettlementEntity();
        e.settlementId = s.settlementId();
        e.executionId = s.executionId();
        e.corridorId = s.corridorId();
        e.leadParticipantCbCode = s.leadParticipantCbCode();
        e.participantBankCode = s.participantBankCode();
        e.sourceWalletId = s.sourceWalletId();
        e.counterpartyWalletRef = s.counterpartyWalletRef();
        e.sourceCurrency = s.sourceCurrency();
        e.targetCurrency = s.targetCurrency();
        e.sourceAmountMinor = s.sourceAmountMinor();
        e.fxRateBps = s.fxRateBps();
        e.targetAmountMinor = s.targetAmountMinor();
        e.governanceStatus = s.governanceStatus();
        e.controlState = s.controlState();
        e.dryRun = s.dryRun();
        e.jisrGatewayRef = s.jisrGatewayRef();
        e.initiatedBy = s.initiatedBy();
        e.holdReason = s.holdReason();
        e.complianceDecidedBy = s.complianceDecidedBy();
        e.complianceDecidedAt = s.complianceDecidedAt();
        e.idempotencyKey = s.idempotencyKey();
        e.reqHash = s.reqHash();
        e.auditId = s.auditId();
        e.eventId = s.eventId();
        e.traceparent = s.traceparent();
        e.createdAt = s.createdAt();
        e.bookedAt = s.bookedAt();
        e.settledAt = s.settledAt();
        e.reversedAt = s.reversedAt();
        e.version = s.version();
        e.forceInsert = (s.version() == null);
        return e;
    }

    public CbdcJisrKazakhstanSettlement toDomain() {
        return new CbdcJisrKazakhstanSettlement(
                settlementId,
                executionId,
                corridorId,
                leadParticipantCbCode,
                participantBankCode,
                sourceWalletId,
                counterpartyWalletRef,
                sourceCurrency,
                targetCurrency,
                sourceAmountMinor,
                fxRateBps,
                targetAmountMinor,
                governanceStatus,
                controlState,
                dryRun,
                jisrGatewayRef,
                initiatedBy,
                holdReason,
                complianceDecidedBy,
                complianceDecidedAt,
                idempotencyKey,
                reqHash,
                auditId,
                eventId,
                traceparent,
                createdAt,
                bookedAt,
                settledAt,
                reversedAt,
                version
        );
    }
}
