package com.enterprise.openfinance.personalfinancialdata.infrastructure.integration;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("unit")
class RequireDockerInCiTest {

    @Test
    void shouldFailInsteadOfSkippingWhenCiHasNoDocker() {
        RequireDockerInCi gate = new RequireDockerInCi(() -> true, () -> false);

        assertThat(gate.evaluateExecutionCondition(null).isDisabled()).isFalse();
        assertThatThrownBy(() -> gate.beforeAll(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CI=true requires Docker");
    }

    @Test
    void shouldSkipOnlyOutsideCiWhenDockerIsMissing() {
        RequireDockerInCi gate = new RequireDockerInCi(() -> false, () -> false);

        assertThat(gate.evaluateExecutionCondition(null).isDisabled()).isTrue();
    }

    @Test
    void shouldRunWheneverDockerIsAvailable() {
        for (boolean ci : new boolean[] {true, false}) {
            RequireDockerInCi gate = new RequireDockerInCi(() -> ci, () -> true);

            assertThat(gate.evaluateExecutionCondition(null).isDisabled()).isFalse();
            assertThatCode(() -> gate.beforeAll(null)).doesNotThrowAnyException();
        }
    }
}
