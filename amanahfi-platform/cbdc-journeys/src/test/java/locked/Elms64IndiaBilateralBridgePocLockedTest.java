package locked;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Locked RED-first specification test for ELMS-64:
 * [DDH] Bilateral CBDC bridge proof of concept with India (roadmap).
 * Committed read-only (chmod 444) prior to GREEN implementation.
 */
class Elms64IndiaBilateralBridgePocLockedTest {

    private static Path resolveRepoRoot() {
        Path cwd = Path.of("").toAbsolutePath();
        if (Files.exists(cwd.resolve("features/backlog/elms_64.feature"))) {
            return cwd;
        }
        Path parent = cwd.getParent() != null ? cwd.getParent().getParent() : cwd;
        if (parent != null && Files.exists(parent.resolve("features/backlog/elms_64.feature"))) {
            return parent;
        }
        return cwd;
    }

    @Test
    void gherkinSpecificationsAndAdrExistForElms64() throws Exception {
        Path root = resolveRepoRoot();
        Path backlogFeature = root.resolve("features/backlog/elms_64.feature");
        assertThat(Files.exists(backlogFeature))
                .as("Missing features/backlog/elms_64.feature")
                .isTrue();
        String backlogText = Files.readString(backlogFeature);
        assertThat(backlogText).contains("@ELMS-64", "@happy", "@negative", "@idempotency");

        Path cbdcFeature = root.resolve(
                "amanahfi-platform/cbdc-journeys/src/test/resources/features/12_elms_64_india_bilateral_bridge_poc.feature");
        assertThat(Files.exists(cbdcFeature))
                .as("Missing executable CBDC Gherkin feature 12_elms_64_india_bilateral_bridge_poc.feature")
                .isTrue();

        Path adr = root.resolve("docs/architecture/decisions/ADR-024-india-bilateral-cbdc-bridge-poc.md");
        assertThat(Files.exists(adr))
                .as("Missing ADR-024 for UAE-India bilateral CBDC bridge PoC")
                .isTrue();
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void indiaBridgeControlRecordEnforcesExplicitBianStateTransitionsAndFxQuote() throws Exception {
        Class<?> stateEnum = Class.forName(
                "com.amanahfi.cbdc.journeys.indiabridge.domain.model.CbdcIndiaBridgeControlState");
        Object initiated = Enum.valueOf((Class<Enum>) stateEnum, "INITIATED");
        Object booked = Enum.valueOf((Class<Enum>) stateEnum, "BOOKED");
        Object settled = Enum.valueOf((Class<Enum>) stateEnum, "SETTLED");
        Object reversed = Enum.valueOf((Class<Enum>) stateEnum, "REVERSED");

        Method canTransitionTo = stateEnum.getMethod("canTransitionTo", stateEnum);
        assertThat((Boolean) canTransitionTo.invoke(initiated, booked)).isTrue();
        assertThat((Boolean) canTransitionTo.invoke(booked, settled)).isTrue();
        assertThat((Boolean) canTransitionTo.invoke(booked, reversed)).isTrue();
        assertThat((Boolean) canTransitionTo.invoke(settled, reversed)).isTrue();
        // Illegal jump INITIATED -> SETTLED must be disallowed (BIAN explicit state transition rule)
        assertThat((Boolean) canTransitionTo.invoke(initiated, settled)).isFalse();

        Method assertTransitionTo = stateEnum.getMethod("assertTransitionTo", stateEnum);
        assertThatThrownBy(() -> {
            try {
                assertTransitionTo.invoke(initiated, settled);
            } catch (java.lang.reflect.InvocationTargetException ite) {
                throw ite.getTargetException();
            }
        }).isInstanceOf(Class.forName(
                "com.amanahfi.cbdc.journeys.indiabridge.domain.exception.CbdcIndiaBridgeBusinessException"));

        Class<?> corridorClass = Class.forName(
                "com.amanahfi.cbdc.journeys.indiabridge.domain.model.CbdcIndiaBridgeCorridor");
        Method uaeIndiaFactory = corridorClass.getMethod("uaeToIndiaRbi", long.class);
        Object corridor = uaeIndiaFactory.invoke(null, 228_500L); // 1 AED = 22.85 INR (228,500 bps)
        Method issueQuote = corridorClass.getMethod("issueFxQuote", String.class, BigInteger.class, Instant.class, long.class);
        Instant now = Instant.parse("2026-12-31T00:00:00Z");
        Object quote = issueQuote.invoke(corridor, "Q-UAE-IN-1", BigInteger.valueOf(100_00L), now, 120L);
        Method targetMinor = quote.getClass().getMethod("targetAmountMinor");
        assertThat((BigInteger) targetMinor.invoke(quote)).isEqualByComparingTo(BigInteger.valueOf(2_285_00L));
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void indiaBridgePocStatusFailsClosedWhenAnnouncedSpecIsPendingAndPropertiesValidateLiveMtlsAndBudgets() throws Exception {
        Class<?> statusEnum = Class.forName(
                "com.amanahfi.cbdc.journeys.indiabridge.domain.model.CbdcIndiaBridgePocStatus");
        Object announcedPending = Enum.valueOf((Class<Enum>) statusEnum, "ANNOUNCED_POC_SPEC_PENDING");
        Object simulationActive = Enum.valueOf((Class<Enum>) statusEnum, "POC_SIMULATION_ACTIVE");

        Method assertSimulationPermitted = statusEnum.getMethod("assertSimulationPermitted");
        assertThatThrownBy(() -> {
            try {
                assertSimulationPermitted.invoke(announcedPending);
            } catch (java.lang.reflect.InvocationTargetException ite) {
                throw ite.getTargetException();
            }
        }).hasMessageContaining("India");

        assertSimulationPermitted.invoke(simulationActive);

        Class<?> propsClass = Class.forName(
                "com.amanahfi.cbdc.journeys.indiabridge.infrastructure.config.CbdcIndiaBridgeProperties");
        Object props = propsClass.getDeclaredConstructor().newInstance();
        propsClass.getMethod("setDryRun", boolean.class).invoke(props, false);
        propsClass.getMethod("setCorridorBaseUrl", String.class).invoke(props, "http://insecure.rbi.example");
        propsClass.getMethod("setMtlsEnabled", boolean.class).invoke(props, false);
        Boolean validLive = (Boolean) propsClass.getMethod("isLiveTransportConfigValid").invoke(props);
        assertThat(validLive).isFalse();
        assertThat((Integer) propsClass.getMethod("getMaxQueriesPerSettle").invoke(props)).isGreaterThan(0);
    }
}
