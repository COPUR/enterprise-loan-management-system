package locked;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Locked RED-first specification test for ELMS-103:
 * [DDH] Next-generation RTGS integration (Montran): high-value settlement & CBDC mint/burn readiness (upcoming).
 * Committed read-only (chmod 444) prior to GREEN implementation.
 */
class Elms103MontranRtgsReadinessLockedTest {

    private static Path resolveRepoRoot() {
        Path cwd = Path.of("").toAbsolutePath();
        if (Files.exists(cwd.resolve("features/backlog/elms_103.feature"))) {
            return cwd;
        }
        Path parent = cwd.getParent() != null ? cwd.getParent().getParent() : cwd;
        if (parent != null && Files.exists(parent.resolve("features/backlog/elms_103.feature"))) {
            return parent;
        }
        return cwd;
    }

    @Test
    void gherkinSpecificationsAdrAndAuditDocExistForElms103() throws Exception {
        Path root = resolveRepoRoot();
        Path backlogFeature = root.resolve("features/backlog/elms_103.feature");
        assertThat(Files.exists(backlogFeature))
                .as("Missing features/backlog/elms_103.feature")
                .isTrue();
        String backlogText = Files.readString(backlogFeature);
        assertThat(backlogText).contains("@ELMS-103", "@happy", "@negative", "@idempotency");

        Path cbdcFeature = root.resolve(
                "amanahfi-platform/cbdc-journeys/src/test/resources/features/13_elms_103_montran_rtgs_readiness.feature");
        assertThat(Files.exists(cbdcFeature))
                .as("Missing executable CBDC Gherkin feature 13_elms_103_montran_rtgs_readiness.feature")
                .isTrue();

        Path adr = root.resolve("docs/architecture/decisions/ADR-025-montran-rtgs-mint-burn-readiness.md");
        assertThat(Files.exists(adr))
                .as("Missing ADR-025 for CBUAE Montran RTGS mint/burn readiness")
                .isTrue();

        Path auditDoc = root.resolve("docs/audit/ELMS-103-MONTRAN-RTGS-READINESS-AUDIT.md");
        assertThat(Files.exists(auditDoc))
                .as("Missing independent audit record docs/audit/ELMS-103-MONTRAN-RTGS-READINESS-AUDIT.md")
                .isTrue();
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void montranRtgsControlRecordEnforcesExplicitBianStateTransitionsAndLiquidityRailInvariants() throws Exception {
        Class<?> stateEnum = Class.forName(
                "com.amanahfi.cbdc.journeys.rtgs.domain.model.CbdcRtgsControlState");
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
                "com.amanahfi.cbdc.journeys.rtgs.domain.exception.CbdcRtgsBusinessException"));

        Class<?> railClass = Class.forName(
                "com.amanahfi.cbdc.journeys.rtgs.domain.model.CbdcRtgsLiquidityRail");
        Method factory = railClass.getMethod("cbuaeMontran", BigInteger.class);
        Object rail = factory.invoke(null, BigInteger.valueOf(500_000_000_00L));
        Method validateAmount = railClass.getMethod("validateAmount", BigInteger.class);
        validateAmount.invoke(rail, BigInteger.valueOf(25_000_00L));
        assertThatThrownBy(() -> {
            try {
                validateAmount.invoke(rail, BigInteger.ZERO);
            } catch (java.lang.reflect.InvocationTargetException ite) {
                throw ite.getTargetException();
            }
        }).isInstanceOf(Class.forName(
                "com.amanahfi.cbdc.journeys.rtgs.domain.exception.CbdcRtgsBusinessException"));
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void montranRtgsReadinessStatusFailsClosedWhenSpecPendingAndPropertiesValidateLiveMtlsAndBudgets() throws Exception {
        Class<?> readinessEnum = Class.forName(
                "com.amanahfi.cbdc.journeys.rtgs.domain.model.CbdcRtgsReadinessStatus");
        Object specPending = Enum.valueOf((Class<Enum>) readinessEnum, "AGREEMENT_SIGNED_SPEC_PENDING");
        Object sandboxActive = Enum.valueOf((Class<Enum>) readinessEnum, "SANDBOX_READINESS_ACTIVE");

        Method assertOperationPermitted = readinessEnum.getMethod("assertOperationPermitted");
        assertThatThrownBy(() -> {
            try {
                assertOperationPermitted.invoke(specPending);
            } catch (java.lang.reflect.InvocationTargetException ite) {
                throw ite.getTargetException();
            }
        }).hasMessageContaining("Montran");

        assertOperationPermitted.invoke(sandboxActive);

        Class<?> propsClass = Class.forName(
                "com.amanahfi.cbdc.journeys.rtgs.infrastructure.config.CbdcMontranRtgsProperties");
        Object props = propsClass.getDeclaredConstructor().newInstance();
        propsClass.getMethod("setDryRun", boolean.class).invoke(props, false);
        propsClass.getMethod("setRtgsBaseUrl", String.class).invoke(props, "http://insecure.montran.example");
        propsClass.getMethod("setMtlsEnabled", boolean.class).invoke(props, false);
        Boolean validLive = (Boolean) propsClass.getMethod("isLiveTransportConfigValid").invoke(props);
        assertThat(validLive).isFalse();
        assertThat((Integer) propsClass.getMethod("getMaxQueriesPerOperation").invoke(props)).isGreaterThan(0);
    }
}
