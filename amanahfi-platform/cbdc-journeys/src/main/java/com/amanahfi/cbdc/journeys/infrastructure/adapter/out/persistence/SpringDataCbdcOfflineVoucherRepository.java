package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SpringDataCbdcOfflineVoucherRepository extends JpaRepository<CbdcOfflineVoucherEntity, String> {

    Optional<CbdcOfflineVoucherEntity> findByPayerWalletIdAndIdempotencyKey(
            String payerWalletId,
            String idempotencyKey
    );
}
