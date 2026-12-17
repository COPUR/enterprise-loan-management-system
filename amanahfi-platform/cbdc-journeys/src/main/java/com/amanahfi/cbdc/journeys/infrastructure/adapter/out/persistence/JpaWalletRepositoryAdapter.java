package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.WalletAggregateRow;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence.SpringDataCbdcLedgerWalletRepository.WalletSummaryProjection;
import org.springframework.stereotype.Component;
import java.math.BigInteger;
import java.time.LocalDate;
import java.util.Optional;

@Component
public class JpaWalletRepositoryAdapter implements CbdcLedgerWalletRepository {
    private final SpringDataCbdcLedgerWalletRepository jpa;
    public JpaWalletRepositoryAdapter(SpringDataCbdcLedgerWalletRepository jpa) { this.jpa = jpa; }
    @Override public CbdcLedgerWallet save(CbdcLedgerWallet w) { return jpa.save(CbdcLedgerWalletEntity.fromDomain(w)).toDomain(); }
    @Override public Optional<CbdcLedgerWallet> findByIdForUpdate(String id) { return jpa.findByIdForUpdate(id).map(CbdcLedgerWalletEntity::toDomain); }
    @Override public Optional<CbdcLedgerWallet> findById(String id) { return jpa.findById(id).map(CbdcLedgerWalletEntity::toDomain); }

    @Override
    public WalletAggregateRow summarizeWallets(LocalDate utcDate) {
        WalletSummaryProjection row = jpa.summarizeWallets(utcDate);
        if (row == null) {
            return new WalletAggregateRow(0L, BigInteger.ZERO, BigInteger.ZERO, BigInteger.ZERO, 0L, 0L, 0L, 0L, 0L);
        }
        return new WalletAggregateRow(
                JpaAggregateNumbers.toLong(row.getTotalWallets()),
                JpaAggregateNumbers.toBigInteger(row.getTotalCirculationMinor()),
                JpaAggregateNumbers.toBigInteger(row.getTotalDepositSweptMinor()),
                JpaAggregateNumbers.toBigInteger(row.getTotalDailySpendMinor()),
                JpaAggregateNumbers.toLong(row.getFrozenWallets()),
                JpaAggregateNumbers.toLong(row.getTier1Count()),
                JpaAggregateNumbers.toLong(row.getTier2Count()),
                JpaAggregateNumbers.toLong(row.getTier3Count()),
                JpaAggregateNumbers.toLong(row.getTier4Count())
        );
    }
}
