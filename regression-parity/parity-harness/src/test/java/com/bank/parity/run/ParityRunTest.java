package com.bank.parity.run;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ParityRunTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-10-08T16:30:00Z"), ZoneOffset.UTC);

    @Test
    void consentExpiryDefaultsToMidnightThirtyDaysAheadSoBothSidesAcceptIt() {
        Map<String, String> vars = ParityRun.withDefaults(Map.of("runId", "r"), CLOCK);

        assertThat(vars).containsEntry("runId", "r").containsEntry("consentExpiry", "2026-11-07T00:00:00Z");
    }

    @Test
    void anExplicitConsentExpiryWins() {
        assertThat(ParityRun.withDefaults(Map.of("consentExpiry", "2027-01-01T00:00:00Z"), CLOCK))
                .containsEntry("consentExpiry", "2027-01-01T00:00:00Z");
    }

    @Test
    void consentExpirySoonIsThirtySecondsAfterTheRunStartsForAConsentThatExpiresDuringTheRun() {
        Map<String, String> vars = ParityRun.withDefaults(Map.of(), CLOCK);

        assertThat(vars).containsEntry("consentExpirySoon", CLOCK.instant().plusSeconds(30).toString());
    }
}
