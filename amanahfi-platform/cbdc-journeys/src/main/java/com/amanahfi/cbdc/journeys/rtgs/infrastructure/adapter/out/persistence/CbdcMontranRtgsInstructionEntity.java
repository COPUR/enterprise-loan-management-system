package com.amanahfi.cbdc.journeys.rtgs.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.rtgs.domain.model.CbdcRtgsControlState;
import com.amanahfi.cbdc.journeys.rtgs.domain.model.CbdcRtgsInstruction;
import com.amanahfi.cbdc.journeys.rtgs.domain.model.CbdcRtgsOperationType;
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
        name = "cbdc_montran_rtgs_instructions",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_cbdc_montran_rtgs_platform_idem", columnNames = {"platform_code", "idempotency_key"})
        },
        indexes = {
                @Index(name = "idx_cbdc_montran_rtgs_platform_cursor", columnList = "platform_code,created_at,instruction_id"),
                @Index(name = "idx_cbdc_montran_rtgs_state_time", columnList = "control_state,created_at")
        }
)
public class CbdcMontranRtgsInstructionEntity implements Persistable<String> {

    @Id
    @Column(name = "instruction_id", length = 128)
    private String instructionId;

    @Column(name = "execution_id", nullable = false, length = 128)
    private String executionId;

    @Column(name = "platform_code", nullable = false, length = 32)
    private String platformCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "operation_type", nullable = false, length = 40)
    private CbdcRtgsOperationType operationType;

    @Column(name = "lfi_bic_code", nullable = false, length = 32)
    private String lfiBicCode;

    @Column(name = "cbdc_wallet_id", nullable = false, length = 128)
    private String cbdcWalletId;

    @Column(name = "rtgs_reserve_account_ref", nullable = false, length = 128)
    private String rtgsReserveAccountRef;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "amount_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger amountMinor;

    @Column(name = "readiness_status", nullable = false, length = 48)
    private String readinessStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "control_state", nullable = false, length = 24)
    private CbdcRtgsControlState controlState;

    @Column(name = "dry_run", nullable = false)
    private boolean dryRun;

    @Column(name = "montran_uetr", length = 128)
    private String montranUetr;

    @Column(name = "iso20022_message_type", nullable = false, length = 32)
    private String iso20022MessageType;

    @Column(name = "initiated_by", nullable = false, length = 128)
    private String initiatedBy;

    @Column(name = "hold_reason", length = 256)
    private String holdReason;

    @Column(name = "approver_subject", length = 128)
    private String approverSubject;

    @Column(name = "approved_at")
    private Instant approvedAt;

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

    protected CbdcMontranRtgsInstructionEntity() {
    }

    @Override
    public String getId() {
        return instructionId;
    }

    @Override
    public boolean isNew() {
        return forceInsert || version == null;
    }

    public void applyStateFromDomain(CbdcRtgsInstruction i) {
        this.readinessStatus = i.readinessStatus();
        this.controlState = i.controlState();
        this.dryRun = i.dryRun();
        this.montranUetr = i.montranUetr();
        this.iso20022MessageType = i.iso20022MessageType();
        this.holdReason = i.holdReason();
        this.approverSubject = i.approverSubject();
        this.approvedAt = i.approvedAt();
        this.auditId = i.auditId();
        this.eventId = i.eventId();
        this.bookedAt = i.bookedAt();
        this.settledAt = i.settledAt();
        this.reversedAt = i.reversedAt();
    }

    public static CbdcMontranRtgsInstructionEntity fromDomain(CbdcRtgsInstruction i) {
        CbdcMontranRtgsInstructionEntity e = new CbdcMontranRtgsInstructionEntity();
        e.instructionId = i.instructionId();
        e.executionId = i.executionId();
        e.platformCode = i.platformCode();
        e.operationType = i.operationType();
        e.lfiBicCode = i.lfiBicCode();
        e.cbdcWalletId = i.cbdcWalletId();
        e.rtgsReserveAccountRef = i.rtgsReserveAccountRef();
        e.currency = i.currency();
        e.amountMinor = i.amountMinor();
        e.readinessStatus = i.readinessStatus();
        e.controlState = i.controlState();
        e.dryRun = i.dryRun();
        e.montranUetr = i.montranUetr();
        e.iso20022MessageType = i.iso20022MessageType();
        e.initiatedBy = i.initiatedBy();
        e.holdReason = i.holdReason();
        e.approverSubject = i.approverSubject();
        e.approvedAt = i.approvedAt();
        e.idempotencyKey = i.idempotencyKey();
        e.reqHash = i.reqHash();
        e.auditId = i.auditId();
        e.eventId = i.eventId();
        e.traceparent = i.traceparent();
        e.createdAt = i.createdAt();
        e.bookedAt = i.bookedAt();
        e.settledAt = i.settledAt();
        e.reversedAt = i.reversedAt();
        e.version = i.version();
        e.forceInsert = (i.version() == null);
        return e;
    }

    public CbdcRtgsInstruction toDomain() {
        return new CbdcRtgsInstruction(
                instructionId,
                executionId,
                platformCode,
                operationType,
                lfiBicCode,
                cbdcWalletId,
                rtgsReserveAccountRef,
                currency,
                amountMinor,
                readinessStatus,
                controlState,
                dryRun,
                montranUetr,
                iso20022MessageType,
                initiatedBy,
                holdReason,
                approverSubject,
                approvedAt,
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
