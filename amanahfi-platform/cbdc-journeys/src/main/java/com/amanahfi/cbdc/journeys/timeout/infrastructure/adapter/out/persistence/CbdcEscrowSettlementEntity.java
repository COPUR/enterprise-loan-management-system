package com.amanahfi.cbdc.journeys.timeout.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.timeout.domain.model.CbdcEscrowSettlement;
import com.amanahfi.cbdc.journeys.timeout.domain.model.CbdcEscrowSettlementState;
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
        name = "cbdc_settlement_escrow_sweeps",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_cbdc_escrow_wallet_idem", columnNames = {"source_wallet_id", "idempotency_key"})
        },
        indexes = {
                @Index(name = "idx_cbdc_escrow_state_timeout", columnList = "control_state,timeout_at"),
                @Index(name = "idx_cbdc_escrow_cursor", columnList = "created_at,settlement_id")
        }
)
public class CbdcEscrowSettlementEntity implements Persistable<String> {

    @Id
    @Column(name = "settlement_id", length = 128)
    private String settlementId;

    @Column(name = "execution_id", nullable = false, length = 128)
    private String executionId;

    @Column(name = "source_wallet_id", nullable = false, length = 128)
    private String sourceWalletId;

    @Column(name = "counterparty_ref", nullable = false, length = 128)
    private String counterpartyRef;

    @Column(name = "amount_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger amountMinor;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "control_state", nullable = false, length = 24)
    private CbdcEscrowSettlementState controlState;

    @Column(name = "swept_to_wallet_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger sweptToWalletMinor;

    @Column(name = "swept_to_deposit_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger sweptToDepositMinor;

    @Column(name = "reconciled", nullable = false)
    private boolean reconciled;

    @Column(name = "initiated_by", nullable = false, length = 128)
    private String initiatedBy;

    @Column(name = "reversal_reason", length = 256)
    private String reversalReason;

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

    @Column(name = "timeout_at", nullable = false)
    private Instant timeoutAt;

    @Column(name = "booked_at")
    private Instant bookedAt;

    @Column(name = "settled_at")
    private Instant settledAt;

    @Column(name = "swept_back_at")
    private Instant sweptBackAt;

    @Version
    @Column(name = "version")
    private Long version;

    @Transient
    private boolean forceInsert;

    protected CbdcEscrowSettlementEntity() {
    }

    @Override
    public String getId() {
        return settlementId;
    }

    @Override
    public boolean isNew() {
        return forceInsert || version == null;
    }

    public void applyStateFromDomain(CbdcEscrowSettlement s) {
        this.controlState = s.controlState();
        this.sweptToWalletMinor = s.sweptToWalletMinor();
        this.sweptToDepositMinor = s.sweptToDepositMinor();
        this.reconciled = s.reconciled();
        this.reversalReason = s.reversalReason();
        this.auditId = s.auditId();
        this.eventId = s.eventId();
        this.bookedAt = s.bookedAt();
        this.settledAt = s.settledAt();
        this.sweptBackAt = s.sweptBackAt();
    }

    public static CbdcEscrowSettlementEntity fromDomain(CbdcEscrowSettlement s) {
        CbdcEscrowSettlementEntity e = new CbdcEscrowSettlementEntity();
        e.settlementId = s.settlementId();
        e.executionId = s.executionId();
        e.sourceWalletId = s.sourceWalletId();
        e.counterpartyRef = s.counterpartyRef();
        e.amountMinor = s.amountMinor();
        e.currency = s.currency();
        e.controlState = s.controlState();
        e.sweptToWalletMinor = s.sweptToWalletMinor();
        e.sweptToDepositMinor = s.sweptToDepositMinor();
        e.reconciled = s.reconciled();
        e.initiatedBy = s.initiatedBy();
        e.reversalReason = s.reversalReason();
        e.idempotencyKey = s.idempotencyKey();
        e.reqHash = s.reqHash();
        e.auditId = s.auditId();
        e.eventId = s.eventId();
        e.traceparent = s.traceparent();
        e.createdAt = s.createdAt();
        e.timeoutAt = s.timeoutAt();
        e.bookedAt = s.bookedAt();
        e.settledAt = s.settledAt();
        e.sweptBackAt = s.sweptBackAt();
        e.version = s.version();
        e.forceInsert = (s.version() == null);
        return e;
    }

    public CbdcEscrowSettlement toDomain() {
        return new CbdcEscrowSettlement(
                settlementId,
                executionId,
                sourceWalletId,
                counterpartyRef,
                amountMinor,
                currency,
                controlState,
                sweptToWalletMinor,
                sweptToDepositMinor,
                reconciled,
                initiatedBy,
                reversalReason,
                idempotencyKey,
                reqHash,
                auditId,
                eventId,
                traceparent,
                createdAt,
                timeoutAt,
                bookedAt,
                settledAt,
                sweptBackAt,
                version
        );
    }
}
