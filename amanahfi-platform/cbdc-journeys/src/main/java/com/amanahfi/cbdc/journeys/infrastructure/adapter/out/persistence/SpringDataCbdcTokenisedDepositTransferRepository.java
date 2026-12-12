package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SpringDataCbdcTokenisedDepositTransferRepository
        extends JpaRepository<CbdcTokenisedDepositTransferEntity, String> {

    Optional<CbdcTokenisedDepositTransferEntity> findByWalletIdAndIdempotencyKey(
            String walletId,
            String idempotencyKey
    );
}
