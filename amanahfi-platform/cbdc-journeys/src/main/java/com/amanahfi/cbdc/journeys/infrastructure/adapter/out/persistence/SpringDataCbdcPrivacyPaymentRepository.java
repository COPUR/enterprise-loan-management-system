package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SpringDataCbdcPrivacyPaymentRepository extends JpaRepository<CbdcPrivacyPaymentEntity, String> {
    Optional<CbdcPrivacyPaymentEntity> findByPayerWalletIdAndIdempotencyKey(String payerWalletId, String idempotencyKey);
}
