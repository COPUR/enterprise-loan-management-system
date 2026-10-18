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
    void consentExpiryBeyondCapDefaultsToMidnightThreeHundredSixtySevenDaysAheadPastTheServiceCap() {
        // OF-CON-04/expiry-367-days: past the 365-day cap on the day the run starts and on the next day too, so a run
        // that crosses midnight UTC before the step still sends an expiry beyond the cap (366 would then be inside it)
        assertThat(ParityRun.withDefaults(Map.of(), CLOCK)).containsEntry("consentExpiryBeyondCap", "2027-10-10T00:00:00Z");
        Clock justBeforeMidnight = Clock.fixed(Instant.parse("2026-10-08T23:59:59Z"), ZoneOffset.UTC);
        Instant expiry = Instant.parse(ParityRun.withDefaults(Map.of(), justBeforeMidnight).get("consentExpiryBeyondCap"));
        Instant stepAfterMidnight = Instant.parse("2026-10-09T23:59:59Z");
        assertThat(expiry).as("beyond the cap for a step played up to a day later")
                .isAfter(stepAfterMidnight.plus(java.time.Duration.ofDays(365)));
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
