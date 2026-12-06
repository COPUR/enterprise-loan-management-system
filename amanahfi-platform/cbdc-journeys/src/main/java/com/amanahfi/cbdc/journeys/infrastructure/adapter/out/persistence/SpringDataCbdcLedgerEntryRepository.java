package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SpringDataCbdcLedgerEntryRepository extends JpaRepository<CbdcLedgerEntryEntity, String> {
    List<CbdcLedgerEntryEntity> findByWalletIdOrderByOccurredAtDesc(String walletId);
}
