package com.amanahfi.accounts.domain.account;

import com.amanahfi.shared.domain.money.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountDomainTest {

    @Test
    void shouldOpenCbdcAndStablecoinWalletsEnforceComplianceAndSettleTransfers() {
        Account cbdcWallet = Account.createCbdcWallet("CUST-100").withIslamicCompliance(true);
        Account savings = Account.create("CUST-100", AccountType.CURRENT, "AED");
        Account stablecoin = Account.createStablecoinWallet("CUST-100", "USDC");
        Account otherOwner = Account.createCbdcWallet("CUST-200");

        assertThat(cbdcWallet.isCbdcEnabled()).isTrue();
        assertThat(cbdcWallet.canSettleInstantly()).isTrue();
        assertThat(cbdcWallet.isIslamicCompliant()).isTrue();
        assertThat(cbdcWallet.canEarnInterest()).isFalse();
        assertThat(cbdcWallet.canParticipateProfitSharing()).isTrue();
        assertThat(cbdcWallet.canInvestInConventionalProducts()).isFalse();
        assertThat(cbdcWallet.canInvestInShariahCompliantProducts()).isTrue();
        assertThat(stablecoin.isStablecoinEnabled()).isTrue();
        assertThat(stablecoin.getStablecoinType()).isEqualTo("USDC");
        assertThat(savings.canEarnInterest()).isTrue();
        assertThat(savings.canInvestInConventionalProducts()).isTrue();

        cbdcWallet.deposit(Money.aed(new BigDecimal("500.00")), "CBDC mint");
        cbdcWallet.withdraw(Money.aed(new BigDecimal("100.00")), "Cash out");
        cbdcWallet.transferTo(savings, Money.aed(new BigDecimal("150.00")), "Internal sweep");

        assertThat(cbdcWallet.getBalance()).isEqualTo(Money.aed(new BigDecimal("250.00")));
        assertThat(savings.getBalance()).isEqualTo(Money.aed(new BigDecimal("150.00")));
        assertThat(cbdcWallet.getTransactions()).hasSize(3);
        assertThat(cbdcWallet.getTransactions().get(0).getAccount()).isSameAs(cbdcWallet);
        assertThat(cbdcWallet.getTransactions().get(0).getTransactionId()).startsWith("TXN-");
        assertThat(cbdcWallet.getDomainEvents()).isNotEmpty();

        assertThatThrownBy(() -> cbdcWallet.transferTo(otherOwner, Money.aed(BigDecimal.TEN), "Bad owner"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> cbdcWallet.transferTo(stablecoin, Money.aed(BigDecimal.TEN), "Bad ccy"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> cbdcWallet.deposit(Money.usd(BigDecimal.TEN), "USD"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> cbdcWallet.withdraw(Money.aed(new BigDecimal("999.00")), "Too much"))
                .isInstanceOf(InsufficientFundsException.class);

        cbdcWallet.clearDomainEvents();
        assertThat(cbdcWallet.getDomainEvents()).isEmpty();
        assertThat(AccountCreatedEvent.class).isNotNull();
        AccountFrozenException causeEx = new AccountFrozenException("frozen", new RuntimeException("aml"));
        assertThat(causeEx.getCause()).hasMessage("aml");
        InsufficientFundsException fundsEx = new InsufficientFundsException("low", new RuntimeException("bal"));
        assertThat(fundsEx.getCause()).hasMessage("bal");

        Account checkEvents = Account.createCbdcWallet("CUST-EVT").withIslamicCompliance(true);
        Account dst = Account.create("CUST-EVT", AccountType.BUSINESS, "AED");
        Account st = Account.createStablecoinWallet("CUST-EVT", "USDT");
        checkEvents.deposit(Money.aed(BigDecimal.valueOf(50)), "in");
        checkEvents.withdraw(Money.aed(BigDecimal.valueOf(10)), "out");
        checkEvents.transferTo(dst, Money.aed(BigDecimal.valueOf(10)), "xfer");
        checkEvents.freeze("audit");
        checkEvents.unfreeze("done");
        assertThat(checkEvents.getDomainEvents()).hasSize(8);
        assertThat(((AccountCreatedEvent) checkEvents.getDomainEvents().get(0)).getAccountId()).startsWith("ACC-");
        assertThat(((CbdcWalletCreatedEvent) checkEvents.getDomainEvents().get(1)).getCustomerId()).isEqualTo("CUST-EVT");
        assertThat(((AccountMarkedIslamicCompliantEvent) checkEvents.getDomainEvents().get(2)).getAccountId()).isNotBlank();
        assertThat(((MoneyDepositedEvent) checkEvents.getDomainEvents().get(3)).getDescription()).isEqualTo("in");
        assertThat(((MoneyWithdrawnEvent) checkEvents.getDomainEvents().get(4)).getDescription()).isEqualTo("out");
        assertThat(((MoneyTransferredEvent) checkEvents.getDomainEvents().get(5)).getDescription()).isEqualTo("xfer");
        assertThat(((AccountFrozenEvent) checkEvents.getDomainEvents().get(6)).getReason()).isEqualTo("audit");
        assertThat(((AccountUnfrozenEvent) checkEvents.getDomainEvents().get(7)).getReason()).isEqualTo("done");
        assertThat(st.getDomainEvents()).hasSize(2);
    }

    @Test
    void shouldEnforceFreezeUnfreezeAndValidationInvariants() {
        Account account = Account.createCbdcWallet("CUST-999");
        account.deposit(Money.aed(new BigDecimal("100.00")), "Seed");
        assertThatThrownBy(() -> account.unfreeze("NOT_FROZEN"))
                .isInstanceOf(IllegalStateException.class);

        account.freeze("AML_HOLD");
        assertThat(account.getStatus()).isEqualTo(AccountStatus.FROZEN);
        assertThat(account.canSettleInstantly()).isFalse();
        assertThatThrownBy(() -> account.deposit(Money.aed(BigDecimal.TEN), "Blocked"))
                .isInstanceOf(AccountFrozenException.class);

        account.unfreeze("CLEARED");
        assertThat(account.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(account.getFreezeReason()).isNull();

        assertThatThrownBy(() -> Account.create(" ", AccountType.SAVINGS, "AED"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Account.create("CUST-1", AccountType.SAVINGS, "AE"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
