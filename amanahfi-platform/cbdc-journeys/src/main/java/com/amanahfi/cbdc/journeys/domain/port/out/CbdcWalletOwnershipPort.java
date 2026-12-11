package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.iam.WalletOwnership;

import java.util.Optional;

/** Resolves the single owner of a wallet; empty when unknown or ambiguous (fail closed). */
public interface CbdcWalletOwnershipPort {
    Optional<WalletOwnership> findByWalletId(String walletId);
}
