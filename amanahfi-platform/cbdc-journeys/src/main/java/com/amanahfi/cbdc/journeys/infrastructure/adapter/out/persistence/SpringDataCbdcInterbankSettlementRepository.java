package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface SpringDataCbdcInterbankSettlementRepository extends JpaRepository<CbdcInterbankSettlementEntity, String> {
    Optional<CbdcInterbankSettlementEntity> findBySenderWalletIdAndIdempotencyKey(String senderWalletId, String idempotencyKey);
}
