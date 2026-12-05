package com.amanahfi.payments.cbdc.domain;

import java.math.BigInteger;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public final class CbdcWallet {

    private final String walletId;
    private final String ownerId;
    private final String lfiId;
    private final String currency;
    private final Instant createdAt;
    private final List<CbdcDomainEvent> domainEvents = new ArrayList<>();

    private BigInteger balanceMinor;
    private CbdcWalletStatus status;
    private String freezeReason;
    private Instant updatedAt;
    private Long version;

    private CbdcWallet(
        String walletId,
        String ownerId,
        String lfiId,
        String currency,
        BigInteger balanceMinor,
        CbdcWalletStatus status,
        String freezeReason,
        Instant createdAt,
        Instant updatedAt,
        Long version
    ) {
        this.walletId = requireNonBlank(walletId, "walletId");
        this.ownerId = requireNonBlank(ownerId, "ownerId");
        this.lfiId = requireNonBlank(lfiId, "lfiId");
        this.currency = requireNonBlank(currency, "currency");
        if (balanceMinor == null || balanceMinor.signum() < 0) {
            throw new InvalidCbdcAmountException("balanceMinor must be non-negative");
        }
        this.balanceMinor = balanceMinor;
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.freezeReason = freezeReason;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
        this.version = version;
    }

    public static CbdcWallet open(
        String walletId,
        String ownerId,
        String lfiId,
        String mandateId,
        Instant now
    ) {
        CbdcWallet wallet = new CbdcWallet(
            walletId,
            ownerId,
            lfiId,
            "AED",
            BigInteger.ZERO,
            CbdcWalletStatus.ACTIVE,
            null,
            now,
            now,
            null
        );
        wallet.domainEvents.add(new CbdcDomainEvent.DigitalDirhamCreatedEvent(
            UUID.randomUUID().toString(),
            wallet.walletId,
            wallet.ownerId,
            wallet.lfiId,
            wallet.balanceMinor,
            normalizeOptional(mandateId),
            now
        ));
        return wallet;
    }

    public static CbdcWallet reconstitute(
        String walletId,
        String ownerId,
        String lfiId,
        String currency,
        BigInteger balanceMinor,
        CbdcWalletStatus status,
        String freezeReason,
        Instant createdAt,
        Instant updatedAt,
        Long version
    ) {
        return new CbdcWallet(
            walletId, ownerId, lfiId, currency, balanceMinor, status, freezeReason, createdAt, updatedAt, version
        );
    }

    public void debit(BigInteger amountMinor, Instant now) {
        if (status == CbdcWalletStatus.FROZEN) {
            throw new WalletFrozenException(walletId);
        }
        if (amountMinor == null || amountMinor.signum() <= 0) {
            throw new InvalidCbdcAmountException("Transfer amount must be strictly positive");
        }
        if (balanceMinor.compareTo(amountMinor) < 0) {
            throw new InsufficientWalletBalanceException(walletId);
        }
        this.balanceMinor = this.balanceMinor.subtract(amountMinor);
        this.updatedAt = now;
    }

    public void credit(BigInteger amountMinor, Instant now) {
        if (status == CbdcWalletStatus.FROZEN) {
            throw new WalletFrozenException(walletId);
        }
        if (amountMinor == null || amountMinor.signum() <= 0) {
            throw new InvalidCbdcAmountException("Credit amount must be strictly positive");
        }
        this.balanceMinor = this.balanceMinor.add(amountMinor);
        this.updatedAt = now;
    }

    public void freeze(String reason, String mandateId, Instant now) {
        String normalizedReason = requireNonBlank(reason, "freezeReason");
        this.status = CbdcWalletStatus.FROZEN;
        this.freezeReason = normalizedReason;
        this.updatedAt = now;
        this.domainEvents.add(new CbdcDomainEvent.DigitalDirhamFrozenEvent(
            UUID.randomUUID().toString(),
            walletId,
            normalizedReason,
            normalizeOptional(mandateId),
            now
        ));
    }

    public List<CbdcDomainEvent> drainDomainEvents() {
        List<CbdcDomainEvent> events = List.copyOf(domainEvents);
        domainEvents.clear();
        return events;
    }

    public void reattachEvents(List<CbdcDomainEvent> events) {
        if (events != null) {
            domainEvents.addAll(events);
        }
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new InvalidCbdcAmountException(field + " must not be blank");
        }
        return value.trim();
    }

    private static String normalizeOptional(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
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

    public BigInteger getBalanceMinor() {
        return balanceMinor;
    }

    public CbdcWalletStatus getStatus() {
        return status;
    }

    public String getFreezeReason() {
        return freezeReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Long getVersion() {
        return version;
    }
}
