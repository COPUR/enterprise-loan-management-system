package com.amanahfi.cbdc.journeys.domain.iam;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Non-shareable wallet ownership value object: exactly one owner subject (JWT sub) per wallet.
 * There is intentionally no operation to add, transfer or share ownership (Ali, 9 Dec 2026).
 */
public final class WalletOwnership {

    private final String walletId;
    private final String ownerSubject;

    private WalletOwnership(String walletId, String ownerSubject) {
        this.walletId = walletId;
        this.ownerSubject = ownerSubject;
    }

    public static WalletOwnership of(String walletId, String ownerSubject) {
        if (walletId == null || walletId.isBlank()) {
            throw new IllegalArgumentException("walletId is required");
        }
        if (ownerSubject == null || ownerSubject.isBlank()) {
            throw new IllegalArgumentException("ownerSubject is required");
        }
        return new WalletOwnership(walletId, ownerSubject);
    }

    /** Builds ownership from persisted owner candidates; zero or more than one candidate fails closed. */
    public static Optional<WalletOwnership> fromOwnerCandidates(String walletId, Set<String> candidates) {
        if (candidates == null || candidates.size() != 1) {
            return Optional.empty();
        }
        return Optional.of(of(walletId, candidates.iterator().next()));
    }

    public String walletId() {
        return walletId;
    }

    public String ownerSubject() {
        return ownerSubject;
    }

    public boolean isOwnedBy(String subject) {
        return ownerSubject.equals(subject);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof WalletOwnership other)) {
            return false;
        }
        return walletId.equals(other.walletId) && ownerSubject.equals(other.ownerSubject);
    }

    @Override
    public int hashCode() {
        return Objects.hash(walletId, ownerSubject);
    }

    @Override
    public String toString() {
        return "WalletOwnership[walletId=" + walletId + ", owner=***]";
    }
}
