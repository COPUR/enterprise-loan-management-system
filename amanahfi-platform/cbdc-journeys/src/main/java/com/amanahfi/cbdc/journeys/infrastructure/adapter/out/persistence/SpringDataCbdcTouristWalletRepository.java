package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface SpringDataCbdcTouristWalletRepository extends JpaRepository<CbdcTouristWalletEntity, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM CbdcTouristWalletEntity t WHERE t.walletId = :walletId")
    Optional<CbdcTouristWalletEntity> findByWalletIdForUpdate(@Param("walletId") String walletId);
}
