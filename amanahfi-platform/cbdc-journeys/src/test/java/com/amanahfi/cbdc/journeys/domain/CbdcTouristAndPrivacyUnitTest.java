package com.amanahfi.cbdc.journeys.domain;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcKycRecord;
import com.amanahfi.cbdc.journeys.domain.model.CbdcPrivacyPaymentRecord;
import com.amanahfi.cbdc.journeys.domain.model.CbdcTouristWallet;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcPrivacyProperties;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CbdcTouristAndPrivacyUnitTest {

    @Test
    void touristWalletEnforcesPassportExpiryLowerTierAndDefundsCleanlyOnExit() {
        Instant now = Instant.parse("2026-12-12T10:00:00Z");
        Instant expires = now.plus(14, ChronoUnit.DAYS);
        CbdcTouristWallet tourist = CbdcTouristWallet.onboard(
                "w-tour-1", "visit-1", "LFI-FAB", "GBR", "P99887766", "AED", expires, now);
        assertThat(tourist.getPassportHash()).isNotBlank().doesNotContain("P99887766");
        assertThat(tourist.getStatus()).isEqualTo(CbdcTouristWallet.Status.ACTIVE);

        tourist.assertUsable(now.plus(1, ChronoUnit.DAYS));
        assertThatThrownBy(() -> tourist.assertUsable(expires.plusSeconds(1)))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .extracting("code")
                .isEqualTo("tourist_wallet_expired");

        BigInteger defunded = tourist.markExited(BigInteger.valueOf(4_500L), "EXIT-DXB-T3", "ACC-HOME-1", now.plus(2, ChronoUnit.DAYS));
        assertThat(defunded).isEqualByComparingTo(BigInteger.valueOf(4_500L));
        assertThat(tourist.getStatus()).isEqualTo(CbdcTouristWallet.Status.EXITED);

        assertThatThrownBy(() -> tourist.assertUsable(now.plus(3, ChronoUnit.DAYS)))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .extracting("code")
                .isEqualTo("tourist_wallet_exited");
        assertThatThrownBy(() -> CbdcTouristWallet.onboard("w-tour-bad", "visit-2", "LFI-FAB", "US", "", "AED", expires, now))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting("code")
                .isEqualTo("invalid_request");
    }

    @Test
    void privacyPolicyHidesSmallValueIdentitiesAndDisclosesAboveThresholdForRegulator() {
        Instant now = Instant.parse("2026-12-12T10:00:00Z");
        BigInteger threshold = BigInteger.valueOf(10_000L);

        CbdcPrivacyPaymentRecord small = CbdcPrivacyPaymentRecord.create(
                "tx-priv-1", "exec-1", "w-payer-1", "w-payee-1", "idem-1",
                BigInteger.valueOf(5_000L), "AED", threshold,
                "aud-1", "evt-1", "00-11111111111111111111111111111111-1111111111111111-01",
                "hash-1", "{}", now);
        assertThat(small.disclosureLevel()).isEqualTo(CbdcPrivacyPaymentRecord.DisclosureLevel.CONTROLLED_ANONYMOUS);
        assertThat(small.identityDisclosed()).isFalse();
        assertThat(small.payerAlias()).startsWith("pseudo-").doesNotContain("w-payer-1");
        assertThat(small.regulatorPayerWalletId()).isNull();
        assertThat(small.regulatorPayeeWalletId()).isNull();

        CbdcPrivacyPaymentRecord large = CbdcPrivacyPaymentRecord.create(
                "tx-priv-2", "exec-2", "w-payer-1", "w-payee-1", "idem-2",
                BigInteger.valueOf(10_001L), "AED", threshold,
                "aud-2", "evt-2", "00-11111111111111111111111111111111-1111111111111112-01",
                "hash-2", "{}", now);
        assertThat(large.disclosureLevel()).isEqualTo(CbdcPrivacyPaymentRecord.DisclosureLevel.FULL_IDENTITY);
        assertThat(large.identityDisclosed()).isTrue();
        assertThat(large.regulatorPayerWalletId()).isEqualTo("w-payer-1");
        assertThat(large.regulatorPayeeWalletId()).isEqualTo("w-payee-1");

        CbdcPrivacyProperties props = new CbdcPrivacyProperties();
        props.setSmallValueThresholdMinor(BigInteger.ZERO);
        assertThat(props.getSmallValueThresholdMinor()).isEqualByComparingTo(BigInteger.ZERO);
        assertThatThrownBy(() -> props.setSmallValueThresholdMinor(BigInteger.valueOf(-1L)))
                .isInstanceOf(IllegalArgumentException.class);

        String boundHash = CbdcTouristWallet.hashPassport("GBR", "P99887766");
        CbdcKycRecord unbound = new CbdcKycRecord("tour-1", CbdcKycRecord.Status.PASSED, "verifier", "ref-1", now, null);
        assertThat(unbound.matchesPassport("GBR", boundHash)).isFalse();

        unbound.updateVerification(CbdcKycRecord.Status.PASSED, "verifier", "ref-2", "gbr", boundHash, now);
        assertThat(unbound.matchesPassport("GBR", boundHash)).isTrue();
        assertThat(unbound.matchesPassport("FRA", boundHash)).isFalse();
        assertThat(unbound.matchesPassport("GBR", CbdcTouristWallet.hashPassport("GBR", "OTHER"))).isFalse();
    }
}
