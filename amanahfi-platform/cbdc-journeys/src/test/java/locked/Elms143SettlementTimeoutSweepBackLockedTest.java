package locked;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Locked RED-first specification test for ELMS-143:
 * CBDC settlement timeout sweep-back and reconciliation (UC-CB-03 / ELMS-FS-23 / ELMS-F23).
 * Committed read-only (chmod 444) prior to GREEN implementation.
 */
class Elms143SettlementTimeoutSweepBackLockedTest {

    private static Path resolveRepoRoot() {
        Path cwd = Path.of("").toAbsolutePath();
        if (Files.exists(cwd.resolve("features/backlog/elms_143.feature"))) {
            return cwd;
        }
        Path parent = cwd.getParent() != null ? cwd.getParent().getParent() : cwd;
        if (parent != null && Files.exists(parent.resolve("features/backlog/elms_143.feature"))) {
            return parent;
        }
        return cwd;
    }

    @Test
    void gherkinFeaturesAndAdrExistForElms143() throws Exception {
        Path root = resolveRepoRoot();
        Path backlogFeature = root.resolve("features/backlog/elms_143.feature");
        assertThat(Files.exists(backlogFeature))
                .as("Missing features/backlog/elms_143.feature")
                .isTrue();
        String backlogText = Files.readString(backlogFeature);
        assertThat(backlogText).contains("@ELMS-143", "@happy", "@negative", "@idempotency", "@UC-CB-03");

        Path cbdcFeature = root.resolve(
                "amanahfi-platform/cbdc-journeys/src/test/resources/features/11_elms_143_settlement_timeout_sweep_back.feature");
        assertThat(Files.exists(cbdcFeature))
                .as("Missing executable CBDC feature 11_elms_143_settlement_timeout_sweep_back.feature")
                .isTrue();

        Path adr = root.resolve(
                "docs/architecture/decisions/ADR-023-cbdc-settlement-timeout-sweep-back-reconciliation.md");
        assertThat(Files.exists(adr))
                .as("Missing ADR-023 for CBDC settlement timeout sweep-back and reconciliation")
                .isTrue();
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void escrowSettlementControlStateEnforcesBianTransitionsFailClosed() throws Exception {
        Class<?> stateEnum = Class.forName(
                "com.amanahfi.cbdc.journeys.timeout.domain.model.CbdcEscrowSettlementState");
        Object initiated = Enum.valueOf((Class<Enum>) stateEnum, "INITIATED");
        Object booked = Enum.valueOf((Class<Enum>) stateEnum, "BOOKED");
        Object settled = Enum.valueOf((Class<Enum>) stateEnum, "SETTLED");
        Object reversed = Enum.valueOf((Class<Enum>) stateEnum, "REVERSED");

        Method canTransitionTo = stateEnum.getMethod("canTransitionTo", stateEnum);
        assertThat((Boolean) canTransitionTo.invoke(initiated, booked)).isTrue();
        assertThat((Boolean) canTransitionTo.invoke(booked, settled)).isTrue();
        assertThat((Boolean) canTransitionTo.invoke(booked, reversed)).isTrue();
        assertThat((Boolean) canTransitionTo.invoke(settled, reversed)).isTrue();
        assertThat((Boolean) canTransitionTo.invoke(initiated, settled)).isFalse();
        assertThat((Boolean) canTransitionTo.invoke(reversed, settled)).isFalse();

        Method assertTransitionTo = stateEnum.getMethod("assertTransitionTo", stateEnum);
        assertThatThrownBy(() -> {
            try {
                assertTransitionTo.invoke(initiated, settled);
            } catch (java.lang.reflect.InvocationTargetException ite) {
                throw ite.getTargetException();
            }
        }).isInstanceOf(Class.forName(
                "com.amanahfi.cbdc.journeys.timeout.domain.exception.CbdcTimeoutSweepBusinessException"));
    }

    @Test
    void timeoutSweepPropertiesEnforceBoundedTimeoutBounds() throws Exception {
        Class<?> propsClass = Class.forName(
                "com.amanahfi.cbdc.journeys.timeout.infrastructure.config.CbdcTimeoutSweepProperties");
        Object props = propsClass.getDeclaredConstructor().newInstance();
        propsClass.getMethod("setDefaultTimeoutSeconds", long.class).invoke(props, 3600L);
        propsClass.getMethod("setMaxTimeoutSeconds", long.class).invoke(props, 600L);
        Boolean validBounds = (Boolean) propsClass.getMethod("isTimeoutBoundsValid").invoke(props);
        assertThat(validBounds).isFalse();

        propsClass.getMethod("setMaxTimeoutSeconds", long.class).invoke(props, 7200L);
        Boolean validNow = (Boolean) propsClass.getMethod("isTimeoutBoundsValid").invoke(props);
        assertThat(validNow).isTrue();
    }
}
