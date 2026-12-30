package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.LedgerSupplyRow;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDepositAccount;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcDepositAccountRepository;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerEntryRepository;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence.SpringDataCbdcLedgerEntryRepository.LedgerSupplyProjection;
import org.springframework.stereotype.Component;

import java.math.BigInteger;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Component
public class JpaDepositAndLedgerAdapters implements CbdcDepositAccountRepository, CbdcLedgerEntryRepository {

    private final SpringDataCbdcDepositAccountRepository depositJpa;
    private final SpringDataCbdcLedgerEntryRepository ledgerJpa;

    public JpaDepositAndLedgerAdapters(
            SpringDataCbdcDepositAccountRepository depositJpa,
            SpringDataCbdcLedgerEntryRepository ledgerJpa
    ) {
        this.depositJpa = depositJpa;
        this.ledgerJpa = ledgerJpa;
    }

    @Override
    public CbdcDepositAccount save(CbdcDepositAccount depositAccount) {
        return depositJpa.save(CbdcDepositAccountEntity.fromDomain(depositAccount)).toDomain();
    }

    @Override
    public Optional<CbdcDepositAccount> findById(String depositAccountId) {
        return depositJpa.findById(depositAccountId).map(CbdcDepositAccountEntity::toDomain);
    }

    @Override
    public Optional<CbdcDepositAccount> findByIdForUpdate(String depositAccountId) {
        return depositJpa.findByIdForUpdate(depositAccountId).map(CbdcDepositAccountEntity::toDomain);
    }

    @Override
    public CbdcLedgerEntry save(CbdcLedgerEntry entry) {
        return ledgerJpa.save(CbdcLedgerEntryEntity.fromDomain(entry)).toDomain();
    }

    @Override
    public List<CbdcLedgerEntry> findByWalletIdOrderByOccurredAtDesc(String walletId) {
        return ledgerJpa.findByWalletIdOrderByOccurredAtDesc(walletId).stream()
                .map(CbdcLedgerEntryEntity::toDomain)
                .toList();
    }

    @Override
    public List<CbdcLedgerEntry> findByWalletIdAndEntryTypeInOrderByOccurredAtDesc(
            String walletId, Collection<CbdcLedgerEntry.EntryType> entryTypes) {
        return ledgerJpa.findByWalletIdAndEntryTypeInOrderByOccurredAtDesc(walletId, entryTypes).stream()
                .map(CbdcLedgerEntryEntity::toDomain)
                .toList();
    }

    @Override
    public LedgerSupplyRow summarizeSupply() {
        LedgerSupplyProjection row = ledgerJpa.summarizeSupply(
                List.of(CbdcLedgerEntry.EntryType.CBDC_WALLET_CREDIT, CbdcLedgerEntry.EntryType.INCOMING_TRANSFER_CREDIT),
                CbdcLedgerEntry.EntryType.SWEEP_DEPOSIT_CREDIT
        );
        if (row == null) {
            return new LedgerSupplyRow(BigInteger.ZERO, BigInteger.ZERO);
        }
        return new LedgerSupplyRow(
                JpaAggregateNumbers.toBigInteger(row.getTotalMintedMinor()),
                JpaAggregateNumbers.toBigInteger(row.getTotalBurnedMinor())
        );
    }
}
