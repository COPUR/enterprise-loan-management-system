package com.amanahfi.cbdc.journeys.domain;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcMbridgeFxQuote;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CbdcMbridgePvpUnitTest {

    @Test
    void quotesCorridorFxConvertsMinorUnitsAndEnforcesExpiryAndSingleUse() {
        Instant now = Instant.parse("2026-12-12T01:05:00Z");
        Instant exp = now.plusSeconds(120);

        CbdcMbridgeFxQuote quote = CbdcMbridgeFxQuote.issue(
                "FXQ-1",
                "w-corp-1",
                "UAE-HK",
                "AED",
                "HKD",
                BigInteger.valueOf(10_000L),
                21_250L,
                now,
                exp
        );
        assertThat(quote.getTargetAmountMinor()).isEqualByComparingTo(BigInteger.valueOf(21_250L));
        assertThat(quote.getStatus()).isEqualTo(CbdcMbridgeFxQuote.Status.OPEN);

        assertThatThrownBy(() -> quote.assertSettleable(exp))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .extracting("code")
                .isEqualTo("fx_quote_expired");

        quote.markSettled(now.plusSeconds(10));
        assertThat(quote.getStatus()).isEqualTo(CbdcMbridgeFxQuote.Status.SETTLED);
        assertThatThrownBy(() -> quote.assertSettleable(now.plusSeconds(20)))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting("code")
                .isEqualTo("fx_quote_already_settled");

        assertThatThrownBy(() -> CbdcMbridgeFxQuote.issue(
                "FXQ-BAD", "w-corp-1", "UAE-XYZ", "AED", "XYZ",
                BigInteger.valueOf(1_000L), 10_000L, now, exp))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .extracting("code")
                .isEqualTo("unsupported_mbridge_corridor");

        assertThatThrownBy(() -> CbdcMbridgeFxQuote.issue(
                "FXQ-NONAED", "w-corp-1", "UAE-HK", "HKD", "AED",
                BigInteger.valueOf(1_000L), 10_000L, now, exp))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .extracting("code")
                .isEqualTo("unsupported_mbridge_corridor");

        var dryRunGateway = new com.amanahfi.cbdc.journeys.infrastructure.adapter.out.corridor.DryRunMbridgeCorridorAdapter(
                true, java.time.Clock.fixed(now, java.time.ZoneOffset.UTC));
        assertThat(dryRunGateway.quoteFxRateBps("UAE-HK", "AED", "HKD")).isEqualTo(21_250L);
        var receipt = dryRunGateway.settlePvp("FXQ-1", "UAE-HK", "AED", "HKD",
                BigInteger.valueOf(10_000L), BigInteger.valueOf(21_250L), "PART-HKMA-01", "00-11111111111111111111111111111111-1111111111111111-01");
        assertThat(receipt.dryRun()).isTrue();
        assertThat(receipt.mbridgeTxRef()).startsWith("mbr-dry-");
        assertThat(dryRunGateway.screenParticipantSanctioned("PART-SA-WATCH", "00-11111111111111111111111111111111-1111111111111111-01")).isTrue();
        assertThat(dryRunGateway.screenParticipantSanctioned("PART-HKMA-01", "00-11111111111111111111111111111111-1111111111111111-01")).isFalse();

        var liveDisabledGateway = new com.amanahfi.cbdc.journeys.infrastructure.adapter.out.corridor.DryRunMbridgeCorridorAdapter(
                false, java.time.Clock.fixed(now, java.time.ZoneOffset.UTC));
        assertThatThrownBy(() -> liveDisabledGateway.quoteFxRateBps("UAE-HK", "AED", "HKD"))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting("code")
                .isEqualTo("mbridge_node_unavailable");
        assertThatThrownBy(() -> liveDisabledGateway.screenParticipantSanctioned("PART-HKMA-01", "00-11111111111111111111111111111111-1111111111111111-01"))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting("code")
                .isEqualTo("mbridge_sanctions_screening_unavailable");
        assertThatThrownBy(() -> liveDisabledGateway.settlePvp("FXQ-1", "UAE-HK", "AED", "HKD",
                BigInteger.valueOf(10_000L), BigInteger.valueOf(21_250L), "PART-HKMA-01", "00-11111111111111111111111111111111-1111111111111111-01"))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting("code")
                .isEqualTo("mbridge_node_unavailable");
    }
}
