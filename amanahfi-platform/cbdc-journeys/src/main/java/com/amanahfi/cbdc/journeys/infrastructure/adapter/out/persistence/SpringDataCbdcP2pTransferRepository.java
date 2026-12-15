package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface SpringDataCbdcP2pTransferRepository extends JpaRepository<CbdcP2pTransferEntity, String> {

    interface TransferSummaryProjection {
        Long getTotalP2pCount();
        Long getSettledP2pCount();
        Long getFailedP2pCount();
        Number getTotalP2pVolumeMinor();
    }

    Optional<CbdcP2pTransferEntity> findBySenderWalletIdAndIdempotencyKey(
            String senderWalletId,
            String idempotencyKey
    );

    @Query("""
            select count(t) as totalP2pCount,
                   coalesce(sum(case when t.status in ('CONFIRMED', 'SETTLED') then 1L else 0L end), 0L) as settledP2pCount,
                   coalesce(sum(case when t.status not in ('CONFIRMED', 'SETTLED') then 1L else 0L end), 0L) as failedP2pCount,
                   sum(case when t.status in ('CONFIRMED', 'SETTLED') then t.amountMinor else null end) as totalP2pVolumeMinor
            from CbdcP2pTransferEntity t
            """)
    TransferSummaryProjection summarizeTransfers();
}
