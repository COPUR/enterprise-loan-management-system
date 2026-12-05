package com.amanahfi.payments.cbdc.infrastructure.web.dto;

import com.amanahfi.payments.cbdc.domain.CbdcMoneyFormat;
import com.amanahfi.payments.cbdc.domain.CbdcWallet;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;

@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = false)
public record WalletBalanceResponse(
    String walletId,
    String ownerId,
    String lfiId,
    String balance,
    long balanceMinor,
    String currency,
    String status,
    String freezeReason,
    Instant updatedAt
) {

    public static WalletBalanceResponse fromDomain(CbdcWallet wallet) {
        return new WalletBalanceResponse(
            wallet.getWalletId(),
            wallet.getOwnerId(),
            wallet.getLfiId(),
            CbdcMoneyFormat.formatMinorUnits(wallet.getBalanceMinor()),
            wallet.getBalanceMinor().longValueExact(),
            wallet.getCurrency(),
            wallet.getStatus().name(),
            wallet.getFreezeReason(),
            wallet.getUpdatedAt()
        );
    }
}
