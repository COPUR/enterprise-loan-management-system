package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface SpringDataCbdcP2pTransferRepository extends JpaRepository<CbdcP2pTransferEntity, String> {

    Optional<CbdcP2pTransferEntity> findBySenderWalletIdAndIdempotencyKey(
            String senderWalletId,
            String idempotencyKey
    );

    @Query("""
            select count(t),
                   sum(case when t.status = 'SETTLED' then 1 else 0 end),
                   sum(case when t.status <> 'SETTLED' then 1 else 0 end),
                   coalesce(sum(t.amountMinor), 0)
            from CbdcP2pTransferEntity t
            """)
    List<Object[]> summarizeTransfers();
}
