package com.bank.parity.oracle.accounts;

import com.amanahfi.accounts.domain.account.Account;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * The monolith's account as its aggregate exposes it: every field is a getter of
 * {@code com.amanahfi.accounts.domain.account.Account}, with the balance as the amount of its {@code Money}
 * (scale 2, HALF_UP). Nothing is added or renamed here, so the differences a parity run reports against
 * svc-acc-accounts-ledger (availableBalance, bookedBalance, category, debitAllowed, ...) are the service's.
 */
public record AccountView(String accountId, String customerId, String accountType, String currency, String status,
                          BigDecimal balance, boolean islamicCompliant, boolean cbdcEnabled, boolean stablecoinEnabled,
                          String stablecoinType, String freezeReason, LocalDateTime createdAt, LocalDateTime updatedAt) {

    public static AccountView of(Account account) {
        return new AccountView(account.getAccountId(), account.getCustomerId(), account.getAccountType().name(),
                account.getCurrency(), account.getStatus().name(), account.getBalance().getAmount(),
                account.isIslamicCompliant(), account.isCbdcEnabled(), account.isStablecoinEnabled(),
                account.getStablecoinType(), account.getFreezeReason(), account.getCreatedAt(), account.getUpdatedAt());
    }
}
