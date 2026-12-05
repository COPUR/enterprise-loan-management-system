package com.amanahfi.payments.cbdc.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CbdcMvpWalletJpaRepository extends JpaRepository<CbdcMvpWalletJpaEntity, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from CbdcMvpWalletJpaEntity w where w.walletId = :walletId")
    Optional<CbdcMvpWalletJpaEntity> findByIdForUpdate(@Param("walletId") String walletId);
}
