package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary;
import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.WalletAggregateRow;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcLedgerWalletRepository;
import org.springframework.stereotype.Component;
import java.math.BigInteger;
import java.util.List;
import java.util.Optional;

@Component
public class JpaWalletRepositoryAdapter implements CbdcLedgerWalletRepository {
    private final SpringDataCbdcLedgerWalletRepository jpa;
    public JpaWalletRepositoryAdapter(SpringDataCbdcLedgerWalletRepository jpa) { this.jpa = jpa; }
    @Override public CbdcLedgerWallet save(CbdcLedgerWallet w) { return jpa.save(CbdcLedgerWalletEntity.fromDomain(w)).toDomain(); }
    @Override public Optional<CbdcLedgerWallet> findByIdForUpdate(String id) { return jpa.findByIdForUpdate(id).map(CbdcLedgerWalletEntity::toDomain); }
    @Override public Optional<CbdcLedgerWallet> findById(String id) { return jpa.findById(id).map(CbdcLedgerWalletEntity::toDomain); }

    @Override
    public WalletAggregateRow summarizeWallets() {
        List<Object[]> rows = jpa.summarizeWallets();
        if (rows.isEmpty()) {
            return new WalletAggregateRow(0L, BigInteger.ZERO, BigInteger.ZERO, BigInteger.ZERO, 0L, 0L, 0L, 0L, 0L);
        }
        Object[] row = rows.get(0);
        return new WalletAggregateRow(
                CbdcDashboardSummary.toLong(row[0]),
                CbdcDashboardSummary.toBigInteger(row[1]),
                CbdcDashboardSummary.toBigInteger(row[2]),
                CbdcDashboardSummary.toBigInteger(row[3]),
                CbdcDashboardSummary.toLong(row[4]),
                CbdcDashboardSummary.toLong(row[5]),
                CbdcDashboardSummary.toLong(row[6]),
                CbdcDashboardSummary.toLong(row[7]),
                CbdcDashboardSummary.toLong(row[8])
        );
    }
}
