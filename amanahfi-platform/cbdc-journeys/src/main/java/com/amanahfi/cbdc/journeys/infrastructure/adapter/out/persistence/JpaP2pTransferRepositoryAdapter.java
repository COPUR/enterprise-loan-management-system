package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.TransferAggregateRow;
import com.amanahfi.cbdc.journeys.domain.model.CbdcP2pTransfer;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcP2pTransferRepository;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence.SpringDataCbdcP2pTransferRepository.TransferSummaryProjection;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

import java.math.BigInteger;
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

    @Override
    public TransferAggregateRow summarizeTransfers() {
        TransferSummaryProjection row = transferJpa.summarizeTransfers();
        if (row == null) {
            return new TransferAggregateRow(0L, 0L, 0L, BigInteger.ZERO);
        }
        return new TransferAggregateRow(
                JpaAggregateNumbers.toLong(row.getTotalP2pCount()),
                JpaAggregateNumbers.toLong(row.getSettledP2pCount()),
                JpaAggregateNumbers.toLong(row.getFailedP2pCount()),
                JpaAggregateNumbers.toBigInteger(row.getTotalP2pVolumeMinor())
        );
    }

    private Optional<CbdcP2pTransfer> detachAndMap(Optional<CbdcP2pTransferEntity> entity) {
        if (entity.isPresent() && entityManager != null) {
            entityManager.detach(entity.get());
        }
        return entity.map(CbdcP2pTransferEntity::toDomain);
    }
}
