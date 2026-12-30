package locked;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Locked RED-first specification test for ELMS-101:
 * [DDH] Jisr Kazakhstan corridor (NBK lead participant): multi-CBDC cross-border settlement & governance.
 * Committed read-only (chmod 444) prior to GREEN implementation.
 */
class Elms101JisrKazakhstanCorridorLockedTest {

    private static Path resolveRepoRoot() {
        Path cwd = Path.of("").toAbsolutePath();
        if (Files.exists(cwd.resolve("features/backlog/elms_101.feature"))) {
            return cwd;
        }
        Path parent = cwd.getParent() != null ? cwd.getParent().getParent() : cwd;
        if (parent != null && Files.exists(parent.resolve("features/backlog/elms_101.feature"))) {
            return parent;
        }
        return cwd;
    }

    @Test
    void gherkinSpecificationsAndAdrExistForElms101() throws Exception {
        Path root = resolveRepoRoot();
        Path backlogFeature = root.resolve("features/backlog/elms_101.feature");
        assertThat(Files.exists(backlogFeature))
                .as("Missing features/backlog/elms_101.feature")
                .isTrue();
        String backlogText = Files.readString(backlogFeature);
        assertThat(backlogText).contains("@ELMS-101", "@happy", "@negative", "@idempotency");

        Path cbdcFeature = root.resolve(
                "amanahfi-platform/cbdc-journeys/src/test/resources/features/10_elms_101_jisr_kazakhstan_nbk.feature");
        assertThat(Files.exists(cbdcFeature))
                .as("Missing executable CBDC Gherkin feature 10_elms_101_jisr_kazakhstan_nbk.feature")
                .isTrue();

        Path adr = root.resolve("docs/architecture/decisions/ADR-022-jisr-kazakhstan-nbk-corridor-governance.md");
        assertThat(Files.exists(adr))
                .as("Missing ADR-022 for Jisr Kazakhstan NBK lead-participant corridor governance")
                .isTrue();
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void jisrKazakhstanControlRecordEnforcesExplicitBianStateTransitionsAndFxConversion() throws Exception {
        Class<?> stateEnum = Class.forName(
                "com.amanahfi.cbdc.journeys.jisrkz.domain.model.CbdcJisrKazakhstanControlState");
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
                "com.amanahfi.cbdc.journeys.jisrkz.domain.exception.CbdcJisrKazakhstanBusinessException"));

        Class<?> corridorClass = Class.forName(
                "com.amanahfi.cbdc.journeys.jisrkz.domain.model.CbdcJisrKazakhstanCorridor");
        Method uaeKzFactory = corridorClass.getMethod("uaeToKazakhstanNbk", long.class);
        Object corridor = uaeKzFactory.invoke(null, 1_360_000L); // 1 AED = 136.00 KZT (1,360,000 bps)
        Method convertMethod = corridorClass.getMethod("convertAedToKztMinor", BigInteger.class);
        BigInteger kztMinor = (BigInteger) convertMethod.invoke(corridor, BigInteger.valueOf(100_00L)); // 100.00 AED
        assertThat(kztMinor).isEqualByComparingTo(BigInteger.valueOf(13_600_00L)); // 13,600.00 KZT
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void jisrKazakhstanGovernanceStateFailsClosedWhenUpcomingSpecIsPendingAndPropertiesValidateLiveMtls() throws Exception {
        Class<?> govEnum = Class.forName(
                "com.amanahfi.cbdc.journeys.jisrkz.domain.model.CbdcJisrLeadGovernanceStatus");
        Object specPending = Enum.valueOf((Class<Enum>) govEnum, "AGREEMENT_SIGNED_SPEC_PENDING");
        Object activeSandbox = Enum.valueOf((Class<Enum>) govEnum, "SANDBOX_RATIFIED_ACTIVE");

        Method assertSettlementPermitted = govEnum.getMethod("assertSettlementPermitted");
        assertThatThrownBy(() -> {
            try {
                assertSettlementPermitted.invoke(specPending);
            } catch (java.lang.reflect.InvocationTargetException ite) {
                throw ite.getTargetException();
            }
        }).hasMessageContaining("NBK");

        // Ratified sandbox governance permits settlement
        assertSettlementPermitted.invoke(activeSandbox);

        Class<?> propsClass = Class.forName(
                "com.amanahfi.cbdc.journeys.jisrkz.infrastructure.config.CbdcJisrKazakhstanProperties");
        Object props = propsClass.getDeclaredConstructor().newInstance();
        propsClass.getMethod("setDryRun", boolean.class).invoke(props, false);
        propsClass.getMethod("setCorridorBaseUrl", String.class).invoke(props, "http://insecure.nbk.example");
        propsClass.getMethod("setMtlsEnabled", boolean.class).invoke(props, false);
        Boolean validLive = (Boolean) propsClass.getMethod("isLiveTransportConfigValid").invoke(props);
        assertThat(validLive).isFalse();
    }
}
