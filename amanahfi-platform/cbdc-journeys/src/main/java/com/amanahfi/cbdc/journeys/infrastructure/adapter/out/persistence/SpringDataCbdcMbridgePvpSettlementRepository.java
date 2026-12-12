package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SpringDataCbdcMbridgePvpSettlementRepository extends JpaRepository<CbdcMbridgePvpSettlementEntity, String> {

    Optional<CbdcMbridgePvpSettlementEntity> findByQuoteId(String quoteId);

    Optional<CbdcMbridgePvpSettlementEntity> findBySourceWalletIdAndIdempotencyKey(
            String sourceWalletId,
            String idempotencyKey
    );
}
