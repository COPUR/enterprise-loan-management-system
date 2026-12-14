package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface SpringDataCbdcLedgerWalletRepository extends JpaRepository<CbdcLedgerWalletEntity, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from CbdcLedgerWalletEntity w where w.walletId = :walletId")
    Optional<CbdcLedgerWalletEntity> findByIdForUpdate(@Param("walletId") String walletId);

    @Query("""
            select count(w),
                   coalesce(sum(w.balanceMinor), 0),
                   coalesce(sum(w.depositSweptMinor), 0),
                   coalesce(sum(w.dailySpentMinor), 0),
                   sum(case when w.frozen = true then 1 else 0 end),
                   sum(case when w.tier = com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier.TIER_1 then 1 else 0 end),
                   sum(case when w.tier = com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier.TIER_2 then 1 else 0 end),
                   sum(case when w.tier = com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier.TIER_3 then 1 else 0 end),
                   sum(case when w.tier = com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier.TIER_4 then 1 else 0 end)
            from CbdcLedgerWalletEntity w
            """)
    List<Object[]> summarizeWallets();
}
