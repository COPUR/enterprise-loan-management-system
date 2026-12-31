package com.amanahfi.cbdc.journeys.indiabridge.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.indiabridge.domain.model.CbdcIndiaBridgeControlState;
import com.amanahfi.cbdc.journeys.indiabridge.domain.model.CbdcIndiaBridgeSettlement;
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
        name = "cbdc_india_bridge_settlements",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_cbdc_india_bridge_corridor_idem", columnNames = {"corridor_id", "idempotency_key"})
        },
        indexes = {
                @Index(name = "idx_cbdc_india_bridge_corridor_cursor", columnList = "corridor_id,created_at,settlement_id"),
                @Index(name = "idx_cbdc_india_bridge_state_time", columnList = "control_state,created_at")
        }
)
public class CbdcIndiaBridgeSettlementEntity implements Persistable<String> {

    @Id
    @Column(name = "settlement_id", length = 128)
    private String settlementId;

    @Column(name = "execution_id", nullable = false, length = 128)
    private String executionId;

    @Column(name = "corridor_id", nullable = false, length = 32)
    private String corridorId;

    @Column(name = "partner_central_bank_code", nullable = false, length = 32)
    private String partnerCentralBankCode;

    @Column(name = "participant_bank_code", nullable = false, length = 64)
    private String participantBankCode;

    @Column(name = "source_wallet_id", nullable = false, length = 128)
    private String sourceWalletId;

    @Column(name = "counterparty_einr_ref", nullable = false, length = 128)
    private String counterpartyDigitalRupeeRef;

    @Column(name = "source_currency", nullable = false, length = 3)
    private String sourceCurrency;

    @Column(name = "target_currency", nullable = false, length = 3)
    private String targetCurrency;

    @Column(name = "source_amount_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger sourceAmountMinor;

    @Column(name = "quote_id", nullable = false, length = 128)
    private String quoteId;

    @Column(name = "fx_rate_bps", nullable = false)
    private long fxRateBps;

    @Column(name = "target_amount_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger targetAmountMinor;

    @Column(name = "compliance_screening_status", nullable = false, length = 32)
    private String complianceScreeningStatus;

    @Column(name = "poc_status", nullable = false, length = 48)
    private String pocStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "control_state", nullable = false, length = 24)
    private CbdcIndiaBridgeControlState controlState;

    @Column(name = "dry_run", nullable = false)
    private boolean dryRun;

    @Column(name = "rbi_bridge_ref", length = 128)
    private String rbiBridgeRef;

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

    protected CbdcIndiaBridgeSettlementEntity() {
    }

    @Override
    public String getId() {
        return settlementId;
    }

    @Override
    public boolean isNew() {
        return forceInsert || version == null;
    }

    public void applyStateFromDomain(CbdcIndiaBridgeSettlement s) {
        this.complianceScreeningStatus = s.complianceScreeningStatus();
        this.pocStatus = s.pocStatus();
        this.controlState = s.controlState();
        this.dryRun = s.dryRun();
        this.rbiBridgeRef = s.rbiBridgeRef();
        this.holdReason = s.holdReason();
        this.complianceDecidedBy = s.complianceDecidedBy();
        this.complianceDecidedAt = s.complianceDecidedAt();
        this.auditId = s.auditId();
        this.eventId = s.eventId();
        this.bookedAt = s.bookedAt();
        this.settledAt = s.settledAt();
        this.reversedAt = s.reversedAt();
    }

    public static CbdcIndiaBridgeSettlementEntity fromDomain(CbdcIndiaBridgeSettlement s) {
        CbdcIndiaBridgeSettlementEntity e = new CbdcIndiaBridgeSettlementEntity();
        e.settlementId = s.settlementId();
        e.executionId = s.executionId();
        e.corridorId = s.corridorId();
        e.partnerCentralBankCode = s.partnerCentralBankCode();
        e.participantBankCode = s.participantBankCode();
        e.sourceWalletId = s.sourceWalletId();
        e.counterpartyDigitalRupeeRef = s.counterpartyDigitalRupeeRef();
        e.sourceCurrency = s.sourceCurrency();
        e.targetCurrency = s.targetCurrency();
        e.sourceAmountMinor = s.sourceAmountMinor();
        e.quoteId = s.quoteId();
        e.fxRateBps = s.fxRateBps();
        e.targetAmountMinor = s.targetAmountMinor();
        e.complianceScreeningStatus = s.complianceScreeningStatus();
        e.pocStatus = s.pocStatus();
        e.controlState = s.controlState();
        e.dryRun = s.dryRun();
        e.rbiBridgeRef = s.rbiBridgeRef();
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

    public CbdcIndiaBridgeSettlement toDomain() {
        return new CbdcIndiaBridgeSettlement(
                settlementId,
                executionId,
                corridorId,
                partnerCentralBankCode,
                participantBankCode,
                sourceWalletId,
                counterpartyDigitalRupeeRef,
                sourceCurrency,
                targetCurrency,
                sourceAmountMinor,
                quoteId,
                fxRateBps,
                targetAmountMinor,
                complianceScreeningStatus,
                pocStatus,
                controlState,
                dryRun,
                rbiBridgeRef,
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
