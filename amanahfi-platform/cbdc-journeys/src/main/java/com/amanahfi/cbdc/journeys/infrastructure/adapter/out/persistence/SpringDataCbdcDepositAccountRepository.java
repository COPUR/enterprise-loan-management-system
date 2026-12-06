package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface SpringDataCbdcDepositAccountRepository extends JpaRepository<CbdcDepositAccountEntity, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from CbdcDepositAccountEntity d where d.depositAccountId = :depositAccountId")
    Optional<CbdcDepositAccountEntity> findByIdForUpdate(@Param("depositAccountId") String depositAccountId);
}
