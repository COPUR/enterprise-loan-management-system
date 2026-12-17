package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcOfflineDevice;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOfflineReconciliationRecord;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcOfflineDeviceRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcOfflineVoucherRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class JpaOfflineAdapters {

    @Component
    public static class OfflineDeviceRepo implements CbdcOfflineDeviceRepository {
        private final SpringDataCbdcOfflineDeviceRepository jpa;

        public OfflineDeviceRepo(SpringDataCbdcOfflineDeviceRepository jpa) {
            this.jpa = jpa;
        }

        @Override
        public CbdcOfflineDevice save(CbdcOfflineDevice device) {
            return jpa.saveAndFlush(CbdcOfflineDeviceEntity.fromDomain(device)).toDomain();
        }

        @Override
        public Optional<CbdcOfflineDevice> findByDeviceId(String deviceId) {
            return jpa.findById(deviceId).map(CbdcOfflineDeviceEntity::toDomain);
        }

        @Override
        public Optional<CbdcOfflineDevice> findByDeviceIdForUpdate(String deviceId) {
            return jpa.findByDeviceIdForUpdate(deviceId).map(CbdcOfflineDeviceEntity::toDomain);
        }

        @Override
        public Optional<CbdcOfflineDevice> findByWalletId(String walletId) {
            return jpa.findByWalletId(walletId).map(CbdcOfflineDeviceEntity::toDomain);
        }
    }

    @Component
    public static class OfflineVoucherRepo implements CbdcOfflineVoucherRepository {
        private final SpringDataCbdcOfflineVoucherRepository jpa;

        @PersistenceContext
        private EntityManager entityManager;

        public OfflineVoucherRepo(SpringDataCbdcOfflineVoucherRepository jpa) {
            this.jpa = jpa;
        }

        @Override
        public CbdcOfflineReconciliationRecord save(CbdcOfflineReconciliationRecord record) {
            return jpa.saveAndFlush(CbdcOfflineVoucherEntity.fromDomain(record)).toDomain();
        }

        @Override
        public Optional<CbdcOfflineReconciliationRecord> findByVoucherId(String voucherId) {
            return detachAndMap(jpa.findById(voucherId));
        }

        @Override
        public Optional<CbdcOfflineReconciliationRecord> findByPayerWalletIdAndIdempotencyKey(
                String payerWalletId,
                String idempotencyKey
        ) {
            return detachAndMap(jpa.findByPayerWalletIdAndIdempotencyKey(payerWalletId, idempotencyKey));
        }

        private Optional<CbdcOfflineReconciliationRecord> detachAndMap(Optional<CbdcOfflineVoucherEntity> entity) {
            if (entity.isPresent() && entityManager != null) {
                entityManager.detach(entity.get());
            }
            return entity.map(CbdcOfflineVoucherEntity::toDomain);
        }
    }
}
