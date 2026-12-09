package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.iam.WalletOwnership;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcWalletOwnershipPort;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.Optional;

/**
 * Resolves the single wallet owner from the approved CB-J1 wallet-opening audit record
 * (the subject that opened the wallet). Bridge until the wallet aggregate stores its owner
 * directly (PR #160); any ambiguity fails closed.
 */
@Component
public class AuditBackedWalletOwnershipAdapter implements CbdcWalletOwnershipPort {

    static final String WALLET_OPENED_PREFIX = "Wallet opened";

    private final EntityManager entityManager;

    public AuditBackedWalletOwnershipAdapter(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<WalletOwnership> findByWalletId(String walletId) {
        if (walletId == null || walletId.isBlank()) {
            return Optional.empty();
        }
        var owners = entityManager.createQuery("""
                        select distinct a.agentId from CbdcAuditDecisionEntity a
                        where a.walletId = :walletId and a.journeyCode = :journey
                          and a.decision = 'APPROVED' and a.reason like :opened
                        """, String.class)
                .setParameter("walletId", walletId)
                .setParameter("journey", CbdcJourneyCode.CB_J1)
                .setParameter("opened", WALLET_OPENED_PREFIX + "%")
                .getResultList();
        return WalletOwnership.fromOwnerCandidates(walletId, new LinkedHashSet<>(owners));
    }
}
