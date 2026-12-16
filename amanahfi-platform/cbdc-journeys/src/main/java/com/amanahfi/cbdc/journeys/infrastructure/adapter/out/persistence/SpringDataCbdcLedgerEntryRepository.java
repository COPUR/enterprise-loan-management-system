package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface SpringDataCbdcLedgerEntryRepository extends JpaRepository<CbdcLedgerEntryEntity, String> {

    interface LedgerSupplyProjection {
        Number getTotalMintedMinor();
        Number getTotalBurnedMinor();
    }

    List<CbdcLedgerEntryEntity> findByWalletIdOrderByOccurredAtDesc(String walletId);

    List<CbdcLedgerEntryEntity> findByWalletIdAndEntryTypeInOrderByOccurredAtDesc(
            String walletId, Collection<CbdcLedgerEntry.EntryType> entryTypes);

    @Query("""
            select sum(case when e.entryType in :mintTypes then e.amountMinor else null end) as totalMintedMinor,
                   sum(case when e.entryType = :burnType then e.amountMinor else null end) as totalBurnedMinor
            from CbdcLedgerEntryEntity e
            """)
    LedgerSupplyProjection summarizeSupply(
            @Param("mintTypes") Collection<CbdcLedgerEntry.EntryType> mintTypes,
            @Param("burnType") CbdcLedgerEntry.EntryType burnType
    );
}
