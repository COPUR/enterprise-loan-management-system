package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface SpringDataCbdcShariaScreeningRepository extends JpaRepository<CbdcShariaScreeningEntity, String> {
    Optional<CbdcShariaScreeningEntity> findBySenderWalletIdAndIdempotencyKey(String senderWalletId, String idempotencyKey);
}
