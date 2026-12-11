package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcP2pTransfer;
import jakarta.persistence.Column;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.math.BigInteger;
import java.time.Instant;

@Entity
@Table(
        name = "cbdc_p2p_transfers",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uq_cbdc_p2p_sender_idem",
                        columnNames = {"sender_wallet_id", "idempotency_key"}
                )
        },
        indexes = {
                @Index(name = "idx_cbdc_p2p_sender_time", columnList = "sender_wallet_id,occurred_at"),
                @Index(name = "idx_cbdc_p2p_recipient_time", columnList = "recipient_wallet_id,occurred_at"),
                @Index(name = "idx_cbdc_p2p_execution", columnList = "execution_id")
        }
)
public class CbdcP2pTransferEntity implements Persistable<String> {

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

    @Column(name = "sender_wallet_id", nullable = false, length = 128)
    private String senderWalletId;

    @Column(name = "recipient_wallet_id", nullable = false, length = 128)
    private String recipientWalletId;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    @Column(name = "amount_minor", nullable = false, precision = 38, scale = 0)
    private BigInteger amountMinor;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "status", nullable = false, length = 32)
    private String status;

    @Column(name = "confirmation_event_id", nullable = false, length = 64)
    private String confirmationEventId;

    @Column(name = "audit_id", nullable = false, length = 128)
    private String auditId;

    @Column(name = "traceparent", nullable = false, length = 64)
    private String traceparent;

    @Column(name = "req_hash", nullable = false, length = 64)
    private String reqHash;

    @Column(name = "response_json", columnDefinition = "TEXT")
    private String responseJson;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    protected CbdcP2pTransferEntity() {
    }

    public static CbdcP2pTransferEntity fromDomain(CbdcP2pTransfer t) {
        CbdcP2pTransferEntity e = new CbdcP2pTransferEntity();
        e.transferId = t.transferId();
        e.executionId = t.executionId();
        e.senderWalletId = t.senderWalletId();
        e.recipientWalletId = t.recipientWalletId();
        e.idempotencyKey = t.idempotencyKey();
        e.amountMinor = t.amountMinor();
        e.currency = t.currency();
        e.status = t.status();
        e.confirmationEventId = t.confirmationEventId();
        e.auditId = t.auditId();
        e.traceparent = t.traceparent();
        e.reqHash = t.reqHash();
        e.responseJson = t.responseJson();
        e.occurredAt = t.occurredAt();
        return e;
    }

    public CbdcP2pTransfer toDomain() {
        return new CbdcP2pTransfer(
                transferId,
                executionId,
                senderWalletId,
                recipientWalletId,
                idempotencyKey,
                amountMinor,
                currency,
                status,
                confirmationEventId,
                auditId,
                traceparent,
                reqHash,
                responseJson,
                occurredAt
        );
    }
}
