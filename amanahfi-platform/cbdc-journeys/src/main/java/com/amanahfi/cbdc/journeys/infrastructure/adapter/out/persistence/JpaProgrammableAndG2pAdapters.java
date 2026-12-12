package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcG2pDisbursement;
import com.amanahfi.cbdc.journeys.domain.model.CbdcProgrammableEscrow;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcG2pDisbursementRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcProgrammableEscrowRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class JpaProgrammableAndG2pAdapters {

    @Component
    public static class ProgrammableEscrowRepo implements CbdcProgrammableEscrowRepository {
        private final SpringDataCbdcProgrammableEscrowRepository jpa;

        public ProgrammableEscrowRepo(SpringDataCbdcProgrammableEscrowRepository jpa) {
            this.jpa = jpa;
        }

        @Override
        public CbdcProgrammableEscrow save(CbdcProgrammableEscrow escrow) {
            return jpa.saveAndFlush(CbdcProgrammableEscrowEntity.fromDomain(escrow)).toDomain();
        }

        @Override
        public Optional<CbdcProgrammableEscrow> findById(String escrowId) {
            return jpa.findById(escrowId).map(CbdcProgrammableEscrowEntity::toDomain);
        }

        @Override
        public Optional<CbdcProgrammableEscrow> findByIdForUpdate(String escrowId) {
            return jpa.findByEscrowIdForUpdate(escrowId).map(CbdcProgrammableEscrowEntity::toDomain);
        }
    }

    @Component
    public static class G2pDisbursementRepo implements CbdcG2pDisbursementRepository {
        private final SpringDataCbdcG2pDisbursementRepository jpa;

        @PersistenceContext
        private EntityManager entityManager;

        public G2pDisbursementRepo(SpringDataCbdcG2pDisbursementRepository jpa) {
            this.jpa = jpa;
        }

        @Override
        public CbdcG2pDisbursement save(CbdcG2pDisbursement batch) {
            return jpa.saveAndFlush(CbdcG2pDisbursementEntity.fromDomain(batch)).toDomain();
        }

        @Override
        public Optional<CbdcG2pDisbursement> findByBatchId(String batchId) {
            return detachAndMap(jpa.findById(batchId));
        }

        @Override
        public Optional<CbdcG2pDisbursement> findBySourceWalletIdAndIdempotencyKey(String sourceWalletId, String idempotencyKey) {
            return detachAndMap(jpa.findBySourceWalletIdAndIdempotencyKey(sourceWalletId, idempotencyKey));
        }

        private Optional<CbdcG2pDisbursement> detachAndMap(Optional<CbdcG2pDisbursementEntity> entity) {
            if (entity.isPresent() && entityManager != null) {
                entityManager.detach(entity.get());
            }
            return entity.map(CbdcG2pDisbursementEntity::toDomain);
        }
    }
}
