package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SpringDataCbdcTokenisedAssetDvpRepository
        extends JpaRepository<CbdcTokenisedAssetDvpEntity, String> {

    Optional<CbdcTokenisedAssetDvpEntity> findByBuyerWalletIdAndIdempotencyKey(
            String buyerWalletId,
            String idempotencyKey
    );
}
