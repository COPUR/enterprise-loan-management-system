package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcDepositAccount;

import java.util.Optional;

public interface CbdcDepositAccountRepository {
    CbdcDepositAccount save(CbdcDepositAccount depositAccount);

    Optional<CbdcDepositAccount> findById(String depositAccountId);

    Optional<CbdcDepositAccount> findByIdForUpdate(String depositAccountId);
}
