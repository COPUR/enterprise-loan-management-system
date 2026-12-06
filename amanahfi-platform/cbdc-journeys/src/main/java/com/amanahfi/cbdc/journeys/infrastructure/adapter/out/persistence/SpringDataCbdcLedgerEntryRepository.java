package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface SpringDataCbdcLedgerEntryRepository extends JpaRepository<CbdcLedgerEntryEntity, String> {
    List<CbdcLedgerEntryEntity> findByWalletIdOrderByOccurredAtDesc(String walletId);

    List<CbdcLedgerEntryEntity> findByWalletIdAndEntryTypeInOrderByOccurredAtDesc(
            String walletId, Collection<CbdcLedgerEntry.EntryType> entryTypes);
}
