package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SpringDataCbdcG2pDisbursementRepository extends JpaRepository<CbdcG2pDisbursementEntity, String> {

    Optional<CbdcG2pDisbursementEntity> findBySourceWalletIdAndIdempotencyKey(
            String sourceWalletId,
            String idempotencyKey
    );
}
