package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SpringDataCbdcP2pTransferRepository extends JpaRepository<CbdcP2pTransferEntity, String> {

    Optional<CbdcP2pTransferEntity> findBySenderWalletIdAndIdempotencyKey(
            String senderWalletId,
            String idempotencyKey
    );
}
