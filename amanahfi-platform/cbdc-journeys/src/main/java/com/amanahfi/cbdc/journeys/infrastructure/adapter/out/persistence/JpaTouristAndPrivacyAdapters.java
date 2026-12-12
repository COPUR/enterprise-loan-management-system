package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcPrivacyPaymentRecord;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTouristWallet;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcPrivacyPaymentRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcTouristWalletRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class JpaTouristAndPrivacyAdapters {

    @Component
    public static class TouristWalletRepo implements CbdcTouristWalletRepository {
        private final SpringDataCbdcTouristWalletRepository jpa;

        @PersistenceContext
        private EntityManager entityManager;

        public TouristWalletRepo(SpringDataCbdcTouristWalletRepository jpa) {
            this.jpa = jpa;
        }

        @Override
        public Optional<CbdcTouristWallet> findByWalletId(String walletId) {
            return jpa.findById(walletId).map(CbdcTouristWalletEntity::toDomain);
        }

        @Override
        public Optional<CbdcTouristWallet> findByWalletIdForUpdate(String walletId) {
            return jpa.findByWalletIdForUpdate(walletId).map(CbdcTouristWalletEntity::toDomain);
        }

        @Override
        public CbdcTouristWallet save(CbdcTouristWallet wallet) {
            CbdcTouristWallet saved = jpa.saveAndFlush(CbdcTouristWalletEntity.fromDomain(wallet)).toDomain();
            return saved;
        }
    }

    @Component
    public static class PrivacyPaymentRepo implements CbdcPrivacyPaymentRepository {
        private final SpringDataCbdcPrivacyPaymentRepository jpa;

        @PersistenceContext
        private EntityManager entityManager;

        public PrivacyPaymentRepo(SpringDataCbdcPrivacyPaymentRepository jpa) {
            this.jpa = jpa;
        }

        @Override
        public Optional<CbdcPrivacyPaymentRecord> findByTransferId(String transferId) {
            Optional<CbdcPrivacyPaymentEntity> entity = jpa.findById(transferId);
            if (entity.isPresent() && entityManager != null) {
                entityManager.detach(entity.get());
            }
            return entity.map(CbdcPrivacyPaymentEntity::toDomain);
        }

        @Override
        public Optional<CbdcPrivacyPaymentRecord> findByPayerWalletIdAndIdempotencyKey(String payerWalletId, String idempotencyKey) {
            Optional<CbdcPrivacyPaymentEntity> entity = jpa.findByPayerWalletIdAndIdempotencyKey(payerWalletId, idempotencyKey);
            if (entity.isPresent() && entityManager != null) {
                entityManager.detach(entity.get());
            }
            return entity.map(CbdcPrivacyPaymentEntity::toDomain);
        }

        @Override
        public CbdcPrivacyPaymentRecord save(CbdcPrivacyPaymentRecord record) {
            return jpa.saveAndFlush(CbdcPrivacyPaymentEntity.fromDomain(record)).toDomain();
        }
    }
}
