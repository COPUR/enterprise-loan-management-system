package com.amanahfi.cbdc.journeys.domain;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcShariaScreening;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcShariaProperties;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.time.Instant;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CbdcShariaComplianceUnitTest {

    @Test
    void shariaScreeningPermitsHalalTradeFinanceAndBlocksRibaOrProhibitedMcc() {
        Instant now = Instant.parse("2026-12-12T15:30:00Z");
        Set<String> prohibitedMccs = Set.of("7995", "5921", "6012");
        Set<String> prohibitedPurposes = Set.of("RIBA_INTEREST", "CONVENTIONAL_INTEREST", "GAMBLING", "SPECULATIVE_DERIVATIVE");

        CbdcShariaScreening approved = CbdcShariaScreening.evaluate(
                "scr-001",
                "w-islamic-1",
                "w-merchant-halal",
                "5411",
                "MURABAHA_GOODS_PURCHASE",
                "SSB-UAE-RES-2026-01",
                BigInteger.valueOf(50_000L),
                "AED",
                prohibitedMccs,
                prohibitedPurposes,
                now
        );

        assertThat(CbdcJourneyCode.CB_15.wireCode()).isEqualTo("CB-15");
        assertThat(approved.decision()).isEqualTo(CbdcShariaScreening.Decision.COMPLIANT);
        assertThat(approved.shariaBoardRuleId()).isEqualTo("SSB-UAE-RES-2026-01");

        assertThatThrownBy(() -> CbdcShariaScreening.evaluate(
                "scr-002", "w-islamic-1", "w-riba-bank", "6012", "RIBA_INTEREST",
                "SSB-UAE-RES-2026-01", BigInteger.valueOf(10_000L), "AED",
                prohibitedMccs, prohibitedPurposes, now))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .extracting("code")
                .isEqualTo("sharia_compliance_violation");

        CbdcShariaProperties props = new CbdcShariaProperties();
        assertThat(props.getBoardRuleId()).isEqualTo("SSB-UAE-RES-2026-01");
        assertThatThrownBy(() -> props.setBoardRuleId(" "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> props.setProhibitedMccs(Set.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> props.setProhibitedPurposes(Set.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
