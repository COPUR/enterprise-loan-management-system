package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface SpringDataCbdcTokenisedDepositAccountRepository
        extends JpaRepository<CbdcTokenisedDepositAccountEntity, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from CbdcTokenisedDepositAccountEntity a "
            + "where a.walletId = :walletId and a.issuerBankCode = :issuerBankCode and a.currency = :currency")
    Optional<CbdcTokenisedDepositAccountEntity> findByWalletIssuerCurrencyForUpdate(
            @Param("walletId") String walletId,
            @Param("issuerBankCode") String issuerBankCode,
            @Param("currency") String currency
    );
}
