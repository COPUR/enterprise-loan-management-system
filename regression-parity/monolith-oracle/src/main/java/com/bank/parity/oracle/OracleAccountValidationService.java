package com.bank.parity.oracle;

import com.bank.payment.application.AccountValidationService;
import com.bank.payment.domain.AccountId;
import com.bank.payment.infrastructure.external.AccountValidationServiceAdapter;
import com.bank.shared.kernel.domain.Money;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * The monolith's account mock plus ACC-44444444 (balance 150000, active, can send and receive), the account lending
 * seeded in svc-pay-initiation-settlement's in-memory adapter so a payment can reach the 50000 to 100000 band and
 * beyond. Every other account is answered by the monolith's own {@link AccountValidationServiceAdapter}, unchanged;
 * the extra account follows that adapter's rules.
 */
@Component
public class OracleAccountValidationService implements AccountValidationService {

    static final String LARGE_ACCOUNT = "ACC-44444444";
    private static final BigDecimal LARGE_BALANCE = BigDecimal.valueOf(150000);

    private final AccountValidationServiceAdapter monolith = new AccountValidationServiceAdapter();

    private static boolean large(AccountId accountId) {
        return LARGE_ACCOUNT.equals(accountId.getValue());
    }

    @Override
    public boolean validateAccount(AccountId accountId) {
        return large(accountId) || monolith.validateAccount(accountId);
    }

    @Override
    public boolean hasBalance(AccountId accountId, Money amount) {
        return large(accountId) ? LARGE_BALANCE.compareTo(amount.getAmount()) >= 0 : monolith.hasBalance(accountId, amount);
    }

    @Override
    public Money getAccountBalance(AccountId accountId) {
        return large(accountId) ? Money.usd(LARGE_BALANCE) : monolith.getAccountBalance(accountId);
    }

    @Override
    public boolean canReceivePayments(AccountId accountId) {
        return large(accountId) || monolith.canReceivePayments(accountId);
    }

    @Override
    public boolean canSendPayments(AccountId accountId) {
        return large(accountId) || monolith.canSendPayments(accountId);
    }
}
