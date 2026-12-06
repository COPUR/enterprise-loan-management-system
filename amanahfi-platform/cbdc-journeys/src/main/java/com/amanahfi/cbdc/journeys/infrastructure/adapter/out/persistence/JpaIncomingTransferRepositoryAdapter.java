package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcIncomingTransfer;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcIncomingTransferRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class JpaIncomingTransferRepositoryAdapter implements CbdcIncomingTransferRepository {

    private final SpringDataCbdcIncomingTransferRepository transferJpa;

    @PersistenceContext
    private EntityManager entityManager;

    public JpaIncomingTransferRepositoryAdapter(SpringDataCbdcIncomingTransferRepository transferJpa) {
        this.transferJpa = transferJpa;
    }

    @Override
    public Optional<CbdcIncomingTransfer> findByTransferId(String transferId) {
        Optional<CbdcIncomingTransferEntity> entity = transferJpa.findById(transferId);
        if (entity.isPresent() && entityManager != null) {
            entityManager.detach(entity.get());
        }
        return entity.map(CbdcIncomingTransferEntity::toDomain);
    }

    @Override
    public CbdcIncomingTransfer save(CbdcIncomingTransfer transfer) {
        return transferJpa.saveAndFlush(CbdcIncomingTransferEntity.fromDomain(transfer)).toDomain();
    }
}
