package com.amanahfi.cbdc.journeys.domain;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTokenisedAssetDvp;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTokenisedAssetDvpResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTokenisedDepositAccount;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTokenisedDepositConversionResult;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTokenisedDepositDirection;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTokenisedDepositTransfer;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.out.custody.DryRunEnsembleCustodyAdapter;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence.CbdcTokenisedAssetDvpEntity;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence.CbdcTokenisedDepositAccountEntity;
import com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence.CbdcTokenisedDepositTransferEntity;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CbdcTokenisedDepositDvPUnitTest {

    @Test
    void tracksTokenisedDepositMintRedeemConservationAndEnsembleFailClosedCustody() {
        Instant now = Instant.parse("2026-12-12T04:00:00Z");

        assertThat(CbdcJourneyCode.fromWireCode("CB-10")).isEqualTo(CbdcJourneyCode.CB_10);
        assertThat(CbdcJourneyCode.fromWireCode("CB-11")).isEqualTo(CbdcJourneyCode.CB_11);

        CbdcTokenisedDepositAccount account = CbdcTokenisedDepositAccount.open(
                "tok-1", "w-1", "FAB-TOK", "AED", now);
        account.mint(BigInteger.valueOf(15_000L), now);
        assertThat(account.getTokenisedBalanceMinor()).isEqualByComparingTo(BigInteger.valueOf(15_000L));

        account.redeem(BigInteger.valueOf(5_000L), now.plusSeconds(10));
        assertThat(account.getTokenisedBalanceMinor()).isEqualByComparingTo(BigInteger.valueOf(10_000L));

        assertThatThrownBy(() -> account.redeem(BigInteger.valueOf(20_000L), now.plusSeconds(20)))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .extracting("code")
                .isEqualTo("insufficient_tokenised_deposit_balance");

        assertThatThrownBy(() -> CbdcTokenisedAssetDvp.validateOrderInputs(
                "dvp-1", "w-same", "w-same", "ENSEMBLE-MMF", "ISIN-1", BigInteger.TEN, BigInteger.valueOf(5_000L), "AED"))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting("code")
                .isEqualTo("same_wallet_not_allowed");

        DryRunEnsembleCustodyAdapter dryRun = new DryRunEnsembleCustodyAdapter(
                true, Clock.fixed(now, ZoneOffset.UTC));
        var receipt = dryRun.executeAtomicAssetDelivery(
                "dvp-1", "w-buyer", "w-seller", "ENSEMBLE-MMF", "ISIN-AE-MMF-001",
                BigInteger.valueOf(100L), BigInteger.valueOf(25_000L), "AED", false,
                "00-11111111111111111111111111111111-1111111111111111-01");
        assertThat(receipt.dryRun()).isTrue();
        assertThat(receipt.custodyTxRef()).startsWith("ens-dry-");

        assertThatThrownBy(() -> dryRun.executeAtomicAssetDelivery(
                "dvp-fail", "w-buyer", "w-seller", "ENSEMBLE-MMF", "UNAVAILABLE-MMF-01",
                BigInteger.valueOf(100L), BigInteger.valueOf(25_000L), "AED", false,
                "00-11111111111111111111111111111111-1111111111111111-01"))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .extracting("code")
                .isEqualTo("dvp_asset_delivery_failed");

        DryRunEnsembleCustodyAdapter liveDisabled = new DryRunEnsembleCustodyAdapter(
                false, Clock.fixed(now, ZoneOffset.UTC));
        assertThatThrownBy(() -> liveDisabled.executeAtomicAssetDelivery(
                "dvp-live", "w-buyer", "w-seller", "ENSEMBLE-MMF", "ISIN-AE-MMF-001",
                BigInteger.valueOf(100L), BigInteger.valueOf(25_000L), "AED", false,
                "00-11111111111111111111111111111111-1111111111111111-01"))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting("code")
                .isEqualTo("ensemble_custody_unavailable");

        CbdcTokenisedDepositAccountEntity acctEntity = CbdcTokenisedDepositAccountEntity.fromDomain(account);
        assertThat(acctEntity.toDomain().getTokenisedBalanceMinor()).isEqualByComparingTo(BigInteger.valueOf(10_000L));

        CbdcTokenisedDepositTransfer convDomain = new CbdcTokenisedDepositTransfer(
                "conv-1", "exec-1", "tok-1", "w-1", "FAB-TOK",
                CbdcTokenisedDepositDirection.MINT_TOKENISED_DEPOSIT, "idem-1234",
                "AED", BigInteger.TEN, BigInteger.ZERO, "aud-1", "evt-1",
                "00-11111111111111111111111111111111-1111111111111111-01", "hash", "{}", now);
        CbdcTokenisedDepositTransferEntity convEntity = CbdcTokenisedDepositTransferEntity.fromDomain(convDomain);
        assertThat(convEntity.getId()).isEqualTo("conv-1");
        assertThat(convEntity.isNew()).isTrue();
        assertThat(convEntity.toDomain()).isEqualTo(convDomain);

        CbdcTokenisedAssetDvp dvpDomain = new CbdcTokenisedAssetDvp(
                "dvp-1", "exec-2", "w-buyer", "w-seller", "idem-1234", "ENSEMBLE-MMF", "ISIN-1",
                BigInteger.ONE, BigInteger.TEN, BigInteger.ZERO, "AED", "ens-dry-1", true,
                "SETTLED", "aud-2", "evt-2", "00-11111111111111111111111111111111-1111111111111111-01", "hash", "{}", now);
        CbdcTokenisedAssetDvpEntity dvpEntity = CbdcTokenisedAssetDvpEntity.fromDomain(dvpDomain);
        assertThat(dvpEntity.getId()).isEqualTo("dvp-1");
        assertThat(dvpEntity.isNew()).isTrue();
        assertThat(dvpEntity.toDomain()).isEqualTo(dvpDomain);

        CbdcTokenisedDepositConversionResult convRes = new CbdcTokenisedDepositConversionResult(
                "conv-1", "exec-1", "tok-1", "w-1", "FAB-TOK",
                CbdcTokenisedDepositDirection.MINT_TOKENISED_DEPOSIT, "AED",
                BigInteger.TEN, BigInteger.ZERO, BigInteger.TEN, BigInteger.TEN,
                "COMPLETED", "aud-1", "evt-1", "tp", false, now);
        assertThat(convRes.asReplay().idempotentReplay()).isTrue();

        CbdcTokenisedAssetDvpResult dvpRes = new CbdcTokenisedAssetDvpResult(
                "dvp-1", "exec-2", "w-buyer", "w-seller", "ENSEMBLE-MMF", "ISIN-1",
                BigInteger.ONE, BigInteger.TEN, BigInteger.ZERO, BigInteger.TEN, BigInteger.TEN,
                "AED", "ens-dry-1", true, "SETTLED", "aud-2", "evt-2", "tp", false, now);
        assertThat(dvpRes.asReplay().idempotentReplay()).isTrue();

        var preCheckWallet = com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet.openOwnedAtLfi(
                com.amanahfi.cbdc.journeys.domain.model.CbdcWalletOwner.of("buyer-u"),
                "w-pre-1", "LFI-FAB", null,
                com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier.TIER_1, "AED", BigInteger.valueOf(5_000L));
        preCheckWallet.receiveIncomingWithSweep(BigInteger.valueOf(20_000L), BigInteger.valueOf(50_000L));
        preCheckWallet.assertCanDebitForTransfer(
                BigInteger.valueOf(5_000L), true, BigInteger.valueOf(10_000L), BigInteger.valueOf(25_000L), java.time.LocalDate.of(2026, 12, 12));
        assertThat(preCheckWallet.getBalanceMinor()).isEqualByComparingTo(BigInteger.valueOf(20_000L));
        assertThatThrownBy(() -> preCheckWallet.assertCanDebitForTransfer(
                BigInteger.ZERO, true, BigInteger.valueOf(10_000L), BigInteger.valueOf(25_000L), java.time.LocalDate.of(2026, 12, 12)))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting("code")
                .isEqualTo("invalid_amount");
        assertThatThrownBy(() -> preCheckWallet.assertCanReceiveIncomingWithSweep(
                BigInteger.valueOf(40_000L), BigInteger.valueOf(50_000L)))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .extracting("code")
                .isEqualTo("no_linked_deposit_account");
    }
}
