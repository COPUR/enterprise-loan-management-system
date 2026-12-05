package com.amanahfi.payments.cbdc.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

@Entity
@Table(name = "cbdc_mvp_wallets")
public class CbdcMvpWalletJpaEntity {

    @Id
    @Column(name = "wallet_id", nullable = false, length = 128)
    private String walletId;

    @Column(name = "owner_id", nullable = false, length = 128)
    private String ownerId;

    @Column(name = "lfi_id", nullable = false, length = 128)
    private String lfiId;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "balance_minor", nullable = false)
    private long balanceMinor;

    @Column(name = "status", nullable = false, length = 32)
    private String status;

    @Column(name = "freeze_reason", length = 256)
    private String freezeReason;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CbdcMvpWalletJpaEntity() {
    }

    public CbdcMvpWalletJpaEntity(
        String walletId,
        String ownerId,
        String lfiId,
        String currency,
        long balanceMinor,
        String status,
        String freezeReason,
        Long version,
        Instant createdAt,
        Instant updatedAt
    ) {
        this.walletId = walletId;
        this.ownerId = ownerId;
        this.lfiId = lfiId;
        this.currency = currency;
        this.balanceMinor = balanceMinor;
        this.status = status;
        this.freezeReason = freezeReason;
        this.version = version;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public String getWalletId() {
        return walletId;
    }

    public String getOwnerId() {
        return ownerId;
    }

    public String getLfiId() {
        return lfiId;
    }

    public String getCurrency() {
        return currency;
    }

    public long getBalanceMinor() {
        return balanceMinor;
    }

    public String getStatus() {
        return status;
    }

    public String getFreezeReason() {
        return freezeReason;
    }

    public Long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
