package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcIncomingTransfer;
import jakarta.persistence.Column;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.math.BigInteger;
import java.time.Instant;

@Entity
@Table(
        name = "cbdc_incoming_transfers",
        indexes = {
                @Index(name = "idx_cbdc_incoming_wallet_time", columnList = "target_wallet_id,occurred_at")
        }
)
public class CbdcIncomingTransferEntity implements Persistable<String> {

    /**
     * Transfer records are append-only: save() must INSERT (persist), never merge. A merge on an assigned id
     * silently UPDATEs a concurrently committed row with the same transferId, letting a duplicate move money.
     * With persist, the primary key on transfer_id rejects the loser (DataIntegrityViolationException -> 409).
     */
    @Transient
    private boolean newRecord = true;

    @Override
    public String getId() {
        return transferId;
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
    @Column(name = "transfer_id", length = 128)
    private String transferId;

    @Column(name = "execution_id", nullable = false, length = 128)
    private String executionId;

    @Column(name = "target_wallet_id", nullable = false, length = 128)
    private String targetWalletId;

    @Column(name = "sender_ref", nullable = false, length = 128)
    private String senderRef;

    @Column(name = "amount_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger amountMinor;

    @Column(name = "credited_wallet_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger creditedWalletMinor;

    @Column(name = "swept_to_deposit_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger sweptToDepositMinor;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "status", nullable = false, length = 32)
    private String status;

    @Column(name = "audit_id", nullable = false, length = 128)
    private String auditId;

    @Column(name = "traceparent", nullable = false, length = 64)
    private String traceparent;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Column(name = "response_json", columnDefinition = "TEXT")
    private String responseJson;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    protected CbdcIncomingTransferEntity() {
    }

    public static CbdcIncomingTransferEntity fromDomain(CbdcIncomingTransfer t) {
        CbdcIncomingTransferEntity e = new CbdcIncomingTransferEntity();
        e.transferId = t.transferId();
        e.executionId = t.executionId();
        e.targetWalletId = t.targetWalletId();
        e.senderRef = t.senderRef();
        e.amountMinor = t.amountMinor();
        e.creditedWalletMinor = t.creditedWalletMinor();
        e.sweptToDepositMinor = t.sweptToDepositMinor();
        e.currency = t.currency();
        e.status = t.status();
        e.auditId = t.auditId();
        e.traceparent = t.traceparent();
        e.requestHash = t.requestHash();
        e.responseJson = t.responseJson();
        e.occurredAt = t.occurredAt();
        return e;
    }

    public CbdcIncomingTransfer toDomain() {
        return new CbdcIncomingTransfer(
                transferId,
                executionId,
                targetWalletId,
                senderRef,
                amountMinor,
                creditedWalletMinor,
                sweptToDepositMinor,
                currency,
                status,
                auditId,
                traceparent,
                requestHash,
                responseJson,
                occurredAt
        );
    }
}
