package com.amanahfi.cbdc.journeys.domain;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletOwner;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CbdcWalletTierUpgradeAndDailyLimitUnitTest {

    @Test
    void enforcesDailySpendCapAndResetsOnUtcDayRollover() {
        CbdcLedgerWallet wallet = CbdcLedgerWallet.openOwnedAtLfi(
                CbdcWalletOwner.of("alice"),
                "w-daily-1",
                "LFI-FAB",
                "DEP-1",
                CbdcWalletTier.TIER_1,
                "AED",
                BigInteger.valueOf(5_000L)
        );
        wallet.creditStrictWithinHoldingLimit(BigInteger.valueOf(50_000L), BigInteger.valueOf(50_000L));

        LocalDate day1 = LocalDate.of(2026, 12, 11);
        BigInteger perTxCap = BigInteger.valueOf(10_000L);
        BigInteger dailyCap = BigInteger.valueOf(25_000L);

        wallet.debitForTransfer(BigInteger.valueOf(10_000L), true, perTxCap, dailyCap, day1);
        wallet.debitForTransfer(BigInteger.valueOf(10_000L), true, perTxCap, dailyCap, day1);

        assertThat(wallet.getDailySpentMinor()).isEqualByComparingTo(BigInteger.valueOf(20_000L));
        assertThat(wallet.getDailySpentDate()).isEqualTo(day1);

        assertThatThrownBy(() -> wallet.debitForTransfer(BigInteger.valueOf(10_000L), true, perTxCap, dailyCap, day1))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .hasMessageContaining("dailyCapMinor")
                .extracting("code")
                .isEqualTo("daily_limit_exceeded");
        assertThat(wallet.getBalanceMinor()).isEqualByComparingTo(BigInteger.valueOf(30_000L));
        assertThat(wallet.getDailySpentMinor()).isEqualByComparingTo(BigInteger.valueOf(20_000L));

        LocalDate day2 = day1.plusDays(1);
        wallet.debitForTransfer(BigInteger.valueOf(10_000L), true, perTxCap, dailyCap, day2);
        assertThat(wallet.getBalanceMinor()).isEqualByComparingTo(BigInteger.valueOf(20_000L));
        assertThat(wallet.getDailySpentMinor()).isEqualByComparingTo(BigInteger.valueOf(10_000L));
        assertThat(wallet.getDailySpentDate()).isEqualTo(day2);
    }

    @Test
    void upgradesTierMonotonicallyAndRejectsInvalidOrFrozenTransitions() {
        CbdcLedgerWallet wallet = CbdcLedgerWallet.openOwnedAtLfi(
                CbdcWalletOwner.of("alice"),
                "w-tier-1",
                "LFI-FAB",
                "DEP-1",
                CbdcWalletTier.TIER_1,
                "AED",
                BigInteger.valueOf(5_000L)
        );

        assertThatThrownBy(() -> wallet.upgradeTier(CbdcWalletTier.TIER_1, BigInteger.valueOf(5_000L)))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .extracting("code")
                .isEqualTo("invalid_tier_transition");

        wallet.upgradeTier(CbdcWalletTier.TIER_2, BigInteger.valueOf(25_000L));
        assertThat(wallet.getTier()).isEqualTo(CbdcWalletTier.TIER_2);
        assertThat(wallet.getOfflineCapMinor()).isEqualByComparingTo(BigInteger.valueOf(25_000L));

        assertThatThrownBy(() -> wallet.upgradeTier(CbdcWalletTier.TIER_1, BigInteger.valueOf(5_000L)))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .extracting("code")
                .isEqualTo("invalid_tier_transition");

        wallet.freeze("AML_HOLD");
        assertThatThrownBy(() -> wallet.upgradeTier(CbdcWalletTier.TIER_3, BigInteger.valueOf(250_000L)))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .extracting("code")
                .isEqualTo("wallet_frozen");
    }

    @Test
    void sweepsExplicitExcessToLinkedDepositOrFailsClosedWhenUnlinked() {
        CbdcLedgerWallet linked = CbdcLedgerWallet.openOwnedAtLfi(
                CbdcWalletOwner.of("alice"),
                "w-sweep-1",
                "LFI-FAB",
                "DEP-1",
                CbdcWalletTier.TIER_2,
                "AED",
                BigInteger.valueOf(25_000L)
        );
        linked.creditStrictWithinHoldingLimit(BigInteger.valueOf(40_000L), BigInteger.valueOf(250_000L));

        BigInteger zeroSweep = linked.sweepExcessToLinkedDeposit(BigInteger.valueOf(50_000L));
        assertThat(zeroSweep).isEqualByComparingTo(BigInteger.ZERO);

        BigInteger swept = linked.sweepExcessToLinkedDeposit(BigInteger.valueOf(15_000L));
        assertThat(swept).isEqualByComparingTo(BigInteger.valueOf(25_000L));
        assertThat(linked.getBalanceMinor()).isEqualByComparingTo(BigInteger.valueOf(15_000L));
        assertThat(linked.getDepositSweptMinor()).isEqualByComparingTo(BigInteger.valueOf(25_000L));

        CbdcLedgerWallet unlinked = CbdcLedgerWallet.openOwnedAtLfi(
                CbdcWalletOwner.of("alice"),
                "w-sweep-2",
                "LFI-FAB",
                null,
                CbdcWalletTier.TIER_2,
                "AED",
                BigInteger.valueOf(25_000L)
        );
        unlinked.creditStrictWithinHoldingLimit(BigInteger.valueOf(20_000L), BigInteger.valueOf(250_000L));

        assertThatThrownBy(() -> unlinked.sweepExcessToLinkedDeposit(BigInteger.valueOf(10_000L)))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .extracting("code")
                .isEqualTo("no_linked_deposit_account");
    }
}
