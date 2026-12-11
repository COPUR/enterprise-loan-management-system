package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcP2pTransfer;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcP2pTransferRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class JpaP2pTransferRepositoryAdapter implements CbdcP2pTransferRepository {

    private final SpringDataCbdcP2pTransferRepository transferJpa;

    @PersistenceContext
    private EntityManager entityManager;

    public JpaP2pTransferRepositoryAdapter(SpringDataCbdcP2pTransferRepository transferJpa) {
        this.transferJpa = transferJpa;
    }

    @Override
    public Optional<CbdcP2pTransfer> findByTransferId(String transferId) {
        return detachAndMap(transferJpa.findById(transferId));
    }

    @Override
    public Optional<CbdcP2pTransfer> findBySenderWalletIdAndIdempotencyKey(String senderWalletId, String idempotencyKey) {
        return detachAndMap(transferJpa.findBySenderWalletIdAndIdempotencyKey(senderWalletId, idempotencyKey));
    }

    @Override
    public CbdcP2pTransfer save(CbdcP2pTransfer transfer) {
        return transferJpa.saveAndFlush(CbdcP2pTransferEntity.fromDomain(transfer)).toDomain();
    }

    private Optional<CbdcP2pTransfer> detachAndMap(Optional<CbdcP2pTransferEntity> entity) {
        if (entity.isPresent() && entityManager != null) {
            entityManager.detach(entity.get());
        }
        return entity.map(CbdcP2pTransferEntity::toDomain);
    }
}
