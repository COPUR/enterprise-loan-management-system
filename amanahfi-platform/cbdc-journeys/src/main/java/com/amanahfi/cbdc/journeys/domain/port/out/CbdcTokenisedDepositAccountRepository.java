package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcTokenisedDepositAccount;

import java.util.Optional;

public interface CbdcTokenisedDepositAccountRepository {
    CbdcTokenisedDepositAccount save(CbdcTokenisedDepositAccount account);
    Optional<CbdcTokenisedDepositAccount> findByWalletIssuerCurrencyForUpdate(
            String walletId, String issuerBankCode, String currency);
}
