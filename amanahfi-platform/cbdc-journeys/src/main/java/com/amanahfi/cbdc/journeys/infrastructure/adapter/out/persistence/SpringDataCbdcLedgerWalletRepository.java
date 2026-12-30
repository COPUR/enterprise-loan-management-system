package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Optional;

public interface SpringDataCbdcLedgerWalletRepository extends JpaRepository<CbdcLedgerWalletEntity, String> {

    interface WalletSummaryProjection {
        Long getTotalWallets();
        Number getTotalCirculationMinor();
        Number getTotalDepositSweptMinor();
        Number getTotalDailySpendMinor();
        Long getFrozenWallets();
        Long getTier1Count();
        Long getTier2Count();
        Long getTier3Count();
        Long getTier4Count();
    }

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from CbdcLedgerWalletEntity w where w.walletId = :walletId")
    Optional<CbdcLedgerWalletEntity> findByIdForUpdate(@Param("walletId") String walletId);

    @Query("""
            select count(w) as totalWallets,
                   coalesce(sum(w.balanceMinor), 0) as totalCirculationMinor,
                   coalesce(sum(w.depositSweptMinor), 0) as totalDepositSweptMinor,
                   sum(case when w.dailySpentDate = :utcDate then w.dailySpentMinor else null end) as totalDailySpendMinor,
                   coalesce(sum(case when w.frozen = true then 1L else 0L end), 0L) as frozenWallets,
                   coalesce(sum(case when w.tier = com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier.TIER_1 then 1L else 0L end), 0L) as tier1Count,
                   coalesce(sum(case when w.tier = com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier.TIER_2 then 1L else 0L end), 0L) as tier2Count,
                   coalesce(sum(case when w.tier = com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier.TIER_3 then 1L else 0L end), 0L) as tier3Count,
                   coalesce(sum(case when w.tier = com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier.TIER_4 then 1L else 0L end), 0L) as tier4Count
            from CbdcLedgerWalletEntity w
            """)
    WalletSummaryProjection summarizeWallets(@Param("utcDate") LocalDate utcDate);
}
