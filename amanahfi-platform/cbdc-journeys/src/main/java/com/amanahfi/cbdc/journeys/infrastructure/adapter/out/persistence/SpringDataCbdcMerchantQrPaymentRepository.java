package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SpringDataCbdcMerchantQrPaymentRepository extends JpaRepository<CbdcMerchantQrPaymentEntity, String> {

    Optional<CbdcMerchantQrPaymentEntity> findBySourceWalletIdAndIdempotencyKey(
            String sourceWalletId,
            String idempotencyKey
    );
}
