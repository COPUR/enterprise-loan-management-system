package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcG2pDisbursement;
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
        name = "cbdc_g2p_disbursements",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uq_cbdc_g2p_source_idem",
                        columnNames = {"source_wallet_id", "idempotency_key"}
                )
        },
        indexes = {
                @Index(name = "idx_cbdc_g2p_source_time", columnList = "source_wallet_id,occurred_at")
        }
)
public class CbdcG2pDisbursementEntity implements Persistable<String> {

    @Transient
    private boolean newRecord = true;

    @Override
    public String getId() {
        return batchId;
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
    @Column(name = "batch_id", length = 128)
    private String batchId;

    @Column(name = "execution_id", nullable = false, length = 128)
    private String executionId;

    @Column(name = "source_wallet_id", nullable = false, length = 128)
    private String sourceWalletId;

    @Column(name = "program_type", nullable = false, length = 32)
    private String programType;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    @Column(name = "recipient_count", nullable = false)
    private int recipientCount;

    @Column(name = "total_disbursed_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger totalDisbursedMinor;

    @Column(name = "total_swept_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger totalSweptMinor;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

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

    public static CbdcG2pDisbursementEntity fromDomain(CbdcG2pDisbursement d) {
        CbdcG2pDisbursementEntity e = new CbdcG2pDisbursementEntity();
        e.batchId = d.batchId();
        e.executionId = d.executionId();
        e.sourceWalletId = d.sourceWalletId();
        e.programType = d.programType().name();
        e.idempotencyKey = d.idempotencyKey();
        e.recipientCount = d.recipientCount();
        e.totalDisbursedMinor = d.totalDisbursedMinor();
        e.totalSweptMinor = d.totalSweptMinor();
        e.currency = d.currency();
        e.status = d.status();
        e.auditId = d.auditId();
        e.eventId = d.eventId();
        e.traceparent = d.traceparent();
        e.reqHash = d.reqHash();
        e.responseJson = d.responseJson();
        e.occurredAt = d.occurredAt();
        return e;
    }

    public CbdcG2pDisbursement toDomain() {
        return new CbdcG2pDisbursement(
                batchId,
                executionId,
                sourceWalletId,
                CbdcG2pDisbursement.ProgramType.valueOf(programType),
                idempotencyKey,
                recipientCount,
                totalDisbursedMinor,
                totalSweptMinor,
                currency,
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
