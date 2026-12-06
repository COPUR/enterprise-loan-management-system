package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface SpringDataCbdcLedgerWalletRepository extends JpaRepository<CbdcLedgerWalletEntity, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from CbdcLedgerWalletEntity w where w.walletId = :walletId")
    Optional<CbdcLedgerWalletEntity> findByIdForUpdate(@Param("walletId") String walletId);
}
