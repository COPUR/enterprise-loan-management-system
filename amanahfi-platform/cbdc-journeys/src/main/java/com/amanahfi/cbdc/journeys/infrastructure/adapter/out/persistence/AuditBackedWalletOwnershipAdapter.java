package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.iam.WalletOwnership;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcWalletOwnershipPort;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.Optional;

/**
 * Resolves the single wallet owner. The wallet's persisted {@code owner_subject} (#160) is authoritative.
 * Only for legacy wallets with no bound owner does it fall back to the approved CB-J1 wallet-opening audit
 * record; any ambiguity there fails closed.
 */
@Component
public class AuditBackedWalletOwnershipAdapter implements CbdcWalletOwnershipPort {

    static final String WALLET_OPENED_PREFIX = "Wallet opened";

    private final EntityManager entityManager;
    private final CbdcLedgerWalletRepository wallets;

    public AuditBackedWalletOwnershipAdapter(EntityManager entityManager, CbdcLedgerWalletRepository wallets) {
        this.entityManager = entityManager;
        this.wallets = wallets;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<WalletOwnership> findByWalletId(String walletId) {
        if (walletId == null || walletId.isBlank()) {
            return Optional.empty();
        }
        String id = walletId.trim();
        var bound = wallets.findById(id).map(w -> w.getOwner()).filter(o -> o != null);
        if (bound.isPresent()) {
            return Optional.of(WalletOwnership.of(id, bound.get().subject()));
        }
        var owners = entityManager.createQuery("""
                        select distinct a.agentId from CbdcAuditDecisionEntity a
                        where a.walletId = :walletId and a.journeyCode = :journey
                          and a.decision = 'APPROVED' and a.reason like :opened
                        """, String.class)
                .setParameter("walletId", id)
                .setParameter("journey", CbdcJourneyCode.CB_J1)
                .setParameter("opened", WALLET_OPENED_PREFIX + "%")
                .getResultList();
        return WalletOwnership.fromOwnerCandidates(id, new LinkedHashSet<>(owners));
    }
}
