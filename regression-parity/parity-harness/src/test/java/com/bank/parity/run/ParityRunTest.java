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
    void consentExpiryLongDefaultsToMidnightTwoHundredDaysAheadInsideTheServiceCapAndBeyondTheOldOne() {
        // OF-CON-04/expiry-within-365-days: past the old 90-day cap, inside the 365-day cap both sides accept
        assertThat(ParityRun.withDefaults(Map.of(), CLOCK)).containsEntry("consentExpiryLong", "2027-04-26T00:00:00Z");
    }

    @Test
    void consentExpiryBeyondCapDefaultsToMidnightThreeHundredSixtySixDaysAheadPastTheServiceCap() {
        // OF-CON-04/expiry-366-days: the first midnight past the 365-day cap, accepted by the monolith only
        assertThat(ParityRun.withDefaults(Map.of(), CLOCK)).containsEntry("consentExpiryBeyondCap", "2027-10-09T00:00:00Z");
    }

    @Test
    void anExplicitConsentExpiryWins() {
        assertThat(ParityRun.withDefaults(Map.of("consentExpiry", "2027-01-01T00:00:00Z"), CLOCK))
                .containsEntry("consentExpiry", "2027-01-01T00:00:00Z");
    }

    @Test
    void consentExpirySoonIsNotARunVariableBecauseEachScenarioTakesItFromItsOwnStart() {
        // LP-09-D13 must not depend on how long the scenarios before it took (ScenarioRunner seeds it)
        assertThat(ParityRun.withDefaults(Map.of(), CLOCK)).doesNotContainKey("consentExpirySoon");
    }
}
