package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcMerchantQrCode;
import com.amanahfi.cbdc.journeys.domain.model.CbdcMerchantQrPayment;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcMerchantQrCodeRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcMerchantQrPaymentRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class JpaMerchantQrAdapters {

    @Component
    public static class QrCodeRepo implements CbdcMerchantQrCodeRepository {
        private final SpringDataCbdcMerchantQrCodeRepository jpa;

        public QrCodeRepo(SpringDataCbdcMerchantQrCodeRepository jpa) {
            this.jpa = jpa;
        }

        @Override
        public CbdcMerchantQrCode save(CbdcMerchantQrCode qrCode) {
            return jpa.saveAndFlush(CbdcMerchantQrCodeEntity.fromDomain(qrCode)).toDomain();
        }

        @Override
        public Optional<CbdcMerchantQrCode> findById(String qrId) {
            return jpa.findById(qrId).map(CbdcMerchantQrCodeEntity::toDomain);
        }

        @Override
        public Optional<CbdcMerchantQrCode> findByIdForUpdate(String qrId) {
            return jpa.findByQrIdForUpdate(qrId).map(CbdcMerchantQrCodeEntity::toDomain);
        }
    }

    @Component
    public static class QrPaymentRepo implements CbdcMerchantQrPaymentRepository {
        private final SpringDataCbdcMerchantQrPaymentRepository jpa;

        @PersistenceContext
        private EntityManager entityManager;

        public QrPaymentRepo(SpringDataCbdcMerchantQrPaymentRepository jpa) {
            this.jpa = jpa;
        }

        @Override
        public CbdcMerchantQrPayment save(CbdcMerchantQrPayment payment) {
            return jpa.saveAndFlush(CbdcMerchantQrPaymentEntity.fromDomain(payment)).toDomain();
        }

        @Override
        public Optional<CbdcMerchantQrPayment> findByPaymentId(String paymentId) {
            return detachAndMap(jpa.findById(paymentId));
        }

        @Override
        public Optional<CbdcMerchantQrPayment> findBySourceWalletIdAndIdempotencyKey(String sourceWalletId, String idempotencyKey) {
            return detachAndMap(jpa.findBySourceWalletIdAndIdempotencyKey(sourceWalletId, idempotencyKey));
        }

        private Optional<CbdcMerchantQrPayment> detachAndMap(Optional<CbdcMerchantQrPaymentEntity> entity) {
            if (entity.isPresent() && entityManager != null) {
                entityManager.detach(entity.get());
            }
            return entity.map(CbdcMerchantQrPaymentEntity::toDomain);
        }
    }
}
