package com.amanahfi.cbdc.journeys.domain;

import com.amanahfi.cbdc.journeys.domain.model.CbdcInterbankSettlement;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyCode;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyDeniedException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcJourneyException;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;
import com.amanahfi.cbdc.journeys.domain.model.CbdcSupervisorySnapshot;
import com.amanahfi.cbdc.journeys.infrastructure.security.CbdcSupervisoryProperties;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CbdcInterbankAndObserverUnitTest {

    @Test
    void interbankCebmSettlementExecutes24x7OutOfHoursAndRejectsSameLfiOrInvalidAmount() {
        Instant weekendOutOfHours = Instant.parse("2026-12-12T22:30:00Z");

        CbdcInterbankSettlement settlement = CbdcInterbankSettlement.settleAtomic(
                "cebm-001",
                "exec-cebm-001",
                "w-lfi-fab",
                "LFI-FAB",
                "w-lfi-adcb",
                "LFI-ADCB",
                BigInteger.valueOf(250_000L),
                BigInteger.ZERO,
                "AED",
                CbdcInterbankSettlement.SettlementWindow.OFF_HOURS_24X7,
                "idem-cebm-001",
                "aud-1",
                "evt-1",
                "00-11111111111111111111111111111111-1111111111111111-01",
                "hash-1",
                "{}",
                weekendOutOfHours
        );

        assertThat(settlement.status()).isEqualTo(CbdcInterbankSettlement.Status.SETTLED);
        assertThat(settlement.settlementWindow()).isEqualTo(CbdcInterbankSettlement.SettlementWindow.OFF_HOURS_24X7);
        assertThat(CbdcJourneyCode.CB_16.wireCode()).isEqualTo("CB-16");
        assertThat(CbdcLedgerEntry.EntryType.CEBM_INTERBANK_DEBIT.name()).isEqualTo("CEBM_INTERBANK_DEBIT");
        assertThat(CbdcLedgerEntry.EntryType.CEBM_INTERBANK_CREDIT.name()).isEqualTo("CEBM_INTERBANK_CREDIT");

        assertThatThrownBy(() -> CbdcInterbankSettlement.settleAtomic(
                "cebm-002", "exec-cebm-002", "w-lfi-fab", "LFI-FAB", "w-lfi-fab-2", "LFI-FAB",
                BigInteger.valueOf(10_000L), BigInteger.ZERO, "AED",
                CbdcInterbankSettlement.SettlementWindow.OFF_HOURS_24X7,
                "idem-cebm-002", "aud-2", "evt-2",
                "00-11111111111111111111111111111111-1111111111111112-01", "hash-2", "{}", weekendOutOfHours))
                .isInstanceOf(CbdcJourneyDeniedException.class)
                .extracting("code")
                .isEqualTo("same_lfi_interbank_not_allowed");

        assertThatThrownBy(() -> CbdcInterbankSettlement.settleAtomic(
                "cebm-003", "exec-cebm-003", "w-lfi-fab", "LFI-FAB", "w-lfi-adcb", "LFI-ADCB",
                BigInteger.ZERO, BigInteger.ZERO, "AED",
                CbdcInterbankSettlement.SettlementWindow.OFF_HOURS_24X7,
                "idem-cebm-003", "aud-3", "evt-3",
                "00-11111111111111111111111111111111-1111111111111113-01", "hash-3", "{}", weekendOutOfHours))
                .isInstanceOf(CbdcJourneyException.class)
                .extracting("code")
                .isEqualTo("invalid_amount");
    }

    @Test
    void supervisoryObserverSnapshotAggregatesCirculationFrozenWalletsAndLimits() {
        Instant observedAt = Instant.parse("2026-12-12T22:35:00Z");

        CbdcSupervisorySnapshot snapshot = CbdcSupervisorySnapshot.capture(
                "obs-001",
                12L,
                2L,
                List.of("w-frozen-1", "w-frozen-2"),
                BigInteger.valueOf(900_000L),
                BigInteger.valueOf(45_000L),
                BigInteger.valueOf(120_000L),
                4L,
                21L,
                List.of("w-near-cap-1"),
                observedAt
        );

        assertThat(CbdcJourneyCode.CB_17.wireCode()).isEqualTo("CB-17");
        assertThat(snapshot.totalWallets()).isEqualTo(14L);
        assertThat(snapshot.activeWallets()).isEqualTo(12L);
        assertThat(snapshot.frozenWallets()).isEqualTo(2L);
        assertThat(snapshot.frozenWalletIds()).containsExactly("w-frozen-1", "w-frozen-2");
        assertThat(snapshot.nearDailyLimitWalletIds()).containsExactly("w-near-cap-1");
        assertThat(snapshot.totalCirculationMinor()).isEqualByComparingTo(BigInteger.valueOf(945_000L));

        CbdcSupervisoryProperties props = new CbdcSupervisoryProperties();
        assertThat(props.getNearLimitRatioBps()).isEqualTo(8000);
        props.setNearLimitRatioBps(9500);
        assertThat(props.getNearLimitRatioBps()).isEqualTo(9500);
        assertThatThrownBy(() -> props.setNearLimitRatioBps(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> props.setNearLimitRatioBps(10001))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
