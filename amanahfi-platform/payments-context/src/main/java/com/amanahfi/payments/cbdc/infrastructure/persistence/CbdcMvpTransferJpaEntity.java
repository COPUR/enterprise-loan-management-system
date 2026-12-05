package com.amanahfi.payments.cbdc.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "cbdc_mvp_transfers")
public class CbdcMvpTransferJpaEntity {

    @Id
    @Column(name = "transfer_id", nullable = false, length = 128)
    private String transferId;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 128)
    private String idempotencyKey;

    @Column(name = "from_wallet_id", nullable = false, length = 128)
    private String fromWalletId;

    @Column(name = "to_wallet_id", nullable = false, length = 128)
    private String toWalletId;

    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "status", nullable = false, length = 32)
    private String status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected CbdcMvpTransferJpaEntity() {
    }

    public CbdcMvpTransferJpaEntity(
        String transferId,
        String idempotencyKey,
        String fromWalletId,
        String toWalletId,
        long amountMinor,
        String currency,
        String status,
        Instant createdAt
    ) {
        this.transferId = transferId;
        this.idempotencyKey = idempotencyKey;
        this.fromWalletId = fromWalletId;
        this.toWalletId = toWalletId;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.status = status;
        this.createdAt = createdAt;
    }

    public String getTransferId() {
        return transferId;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getFromWalletId() {
        return fromWalletId;
    }

    public String getToWalletId() {
        return toWalletId;
    }

    public long getAmountMinor() {
        return amountMinor;
    }

    public String getCurrency() {
        return currency;
    }

    public String getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
