package com.amanahfi.cbdc.journeys.domain;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOfflineDevice;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOfflineVoucher;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletOwner;
import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CbdcOfflinePaymentUnitTest {

    @Test
    void provisionsOfflineBalanceWithinCapAndVerifiesEcdsaVoucherAndMonotonicNonce() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
        kpg.initialize(256);
        KeyPair deviceKp = kpg.generateKeyPair();
        String pubB64 = Base64.getEncoder().encodeToString(deviceKp.getPublic().getEncoded());
        Instant now = Instant.parse("2026-12-12T00:00:00Z");

        CbdcLedgerWallet wallet = CbdcLedgerWallet.openOwnedAtLfi(
                CbdcWalletOwner.of("user-1"),
                "w-offline-1",
                "LFI-001",
                null,
                CbdcWalletTier.TIER_1,
                "AED",
                BigInteger.valueOf(5_000L)
        );
        wallet.creditStrictWithinHoldingLimit(BigInteger.valueOf(10_000L), BigInteger.valueOf(20_000L));
        wallet.provisionOfflineBalance(BigInteger.valueOf(3_000L), BigInteger.valueOf(5_000L));
        assertThat(wallet.getOfflineBalanceMinor()).isEqualByComparingTo(BigInteger.valueOf(3_000L));
        assertThat(wallet.getBalanceMinor()).isEqualByComparingTo(BigInteger.valueOf(7_000L));

        assertThatThrownBy(() -> wallet.provisionOfflineBalance(BigInteger.valueOf(2_500L), BigInteger.valueOf(5_000L)))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .extracting("code")
                .isEqualTo("offline_cap_exceeded");

        CbdcOfflineDevice device = CbdcOfflineDevice.register("dev-1", "w-offline-1", pubB64, now);
        String canonical = CbdcOfflineVoucher.canonicalSigningPayload(
                "VCH-1", "w-offline-1", "w-payee-1", "dev-1", 1L,
                BigInteger.valueOf(1_200L), "AED", "GENESIS", now);
        Signature sig = Signature.getInstance("SHA256withECDSA");
        sig.initSign(deviceKp.getPrivate());
        sig.update(canonical.getBytes(StandardCharsets.UTF_8));
        String signatureB64 = Base64.getEncoder().encodeToString(sig.sign());

        CbdcOfflineVoucher voucher = new CbdcOfflineVoucher(
                "VCH-1", "w-offline-1", "w-payee-1", "dev-1", 1L,
                BigInteger.valueOf(1_200L), "AED", "GENESIS", signatureB64, now);
        voucher.verifySignature(device);
        device.acceptNextNonce(1L, voucher.voucherHash());
        wallet.consumeOfflineBalance(BigInteger.valueOf(1_200L));

        assertThat(device.getLastNonce()).isEqualTo(1L);
        assertThat(wallet.getOfflineBalanceMinor()).isEqualByComparingTo(BigInteger.valueOf(1_800L));
        assertThatThrownBy(() -> device.acceptNextNonce(1L, "other"))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting("code")
                .isEqualTo("offline_double_spend_detected");
        voucher.verifySignature(
                new CbdcOfflineDevice("dev-1", "w-offline-1", pubB64, 0L, "GENESIS", now, null));
        assertThatThrownBy(() -> new CbdcOfflineVoucher(
                "VCH-1", "w-offline-1", "w-payee-1", "dev-1", 1L,
                BigInteger.valueOf(9_999L), "AED", "GENESIS", signatureB64, now).verifySignature(device))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting("code")
                .isEqualTo("invalid_offline_signature");

        assertThatThrownBy(() -> CbdcOfflineDevice.register("dev-bad", "w-offline-1", "not-base64-key", now))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting("code")
                .isEqualTo("invalid_public_key");

        assertThatThrownBy(() -> wallet.consumeOfflineBalance(BigInteger.valueOf(5_000L)))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .extracting("code")
                .isEqualTo("insufficient_offline_balance");

        LocalDate utcDay = LocalDate.of(2026, 12, 12);
        wallet.consumeOfflineBalance(BigInteger.valueOf(1_200L), BigInteger.valueOf(1_500L), utcDay);
        assertThatThrownBy(() -> wallet.consumeOfflineBalance(BigInteger.valueOf(400L), BigInteger.valueOf(1_500L), utcDay))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .extracting("code")
                .isEqualTo("daily_limit_exceeded");
    }
}
