package com.enterprise.openfinance.paymentinitiation.infrastructure.config;

import com.enterprise.openfinance.paymentinitiation.domain.exception.FundsReservationUnavailableException;
import com.enterprise.openfinance.paymentinitiation.domain.model.FundsReservationOutcome;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.FundsReservationPort;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.env.MapPropertySource;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Funds reservation posture per persistence mode (XD-12): the sandbox simulator is the default
 * only in memory mode, a durable mode never starts without an explicit choice, and every
 * adapter is metered.
 */
@Tag("unit")
@ExtendWith(OutputCaptureExtension.class)
class FundsReservationConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withBean(MeterRegistry.class, SimpleMeterRegistry::new)
            .withUserConfiguration(FundsReservationConfiguration.class);

    @Test
    void shouldDefaultToTheSimulatorInMemoryMode() {
        contextRunner.run(context -> assertSimulator(context));
        contextRunner.withPropertyValues(
                "open-finance.persistence.mode=memory",
                "open-finance.funds.reservation.mode="
        ).run(context -> assertSimulator(context));
    }

    @Test
    void shouldFailStartupWithoutAnExplicitModeInDurablePersistence() {
        for (String persistence : new String[] {"jpa", "jdbc"}) {
            contextRunner.withPropertyValues(
                    "open-finance.persistence.mode=" + persistence,
                    "open-finance.funds.reservation.mode="
            ).run(context -> {
                assertThat(context).hasFailed();
                assertThat(context.getStartupFailure())
                        .rootCause()
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("OPF_FUNDS_RESERVATION_MODE");
            });
        }
    }

    /**
     * A present but blank persistence mode is not memory mode, so it must not select the sandbox
     * simulator by default (XD-12, UAE-C18); startup fails naming the key.
     */
    @Test
    void shouldFailStartupWhenThePersistenceModeIsPresentButBlank() {
        for (String blank : new String[] {"", "  "}) {
            contextRunner.withInitializer(context -> context.getEnvironment().getPropertySources().addFirst(
                            new MapPropertySource("blank-mode", Map.of("open-finance.persistence.mode", blank))))
                    .run(context -> {
                        assertThat(context).hasFailed();
                        assertThat(context.getStartupFailure())
                                .hasStackTraceContaining("open-finance.persistence.mode");
                    });
        }
    }

    @Test
    void shouldFailClosedWithTheUnavailableAdapterWhenExplicitlySelected() {
        contextRunner.withPropertyValues(
                "open-finance.persistence.mode=jpa",
                "open-finance.funds.reservation.mode=unavailable"
        ).run(context -> {
            FundsReservationPort port = context.getBean(FundsReservationPort.class);

            assertThatThrownBy(() -> port.reserve("ACC-DEBTOR-001", BigDecimal.TEN, "AED", "R1"))
                    .isInstanceOf(FundsReservationUnavailableException.class);
            assertThat(port.release("R1")).as("nothing was held, so nothing is released").isFalse();
            assertThat(outcome(context, "unavailable")).isOne();
            assertThat(outcome(context, "released")).isZero();
        });
    }

    @Test
    void shouldAllowTheSimulatorAsAnExplicitSandboxOptInOutsideMemoryMode(CapturedOutput output) {
        contextRunner.withPropertyValues(
                "open-finance.persistence.mode=jpa",
                "open-finance.funds.reservation.mode=simulator"
        ).run(context -> assertSimulator(context));

        assertThat(output).contains("sandbox only");
    }

    @Test
    void shouldRejectAnUnknownMode() {
        for (String persistence : new String[] {"memory", "jpa"}) {
            contextRunner.withPropertyValues(
                    "open-finance.persistence.mode=" + persistence,
                    "open-finance.funds.reservation.mode=bogus"
            ).run(context -> {
                assertThat(context).hasFailed();
                assertThat(context.getStartupFailure())
                        .rootCause()
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("open-finance.funds.reservation.mode");
            });
        }
    }

    private static void assertSimulator(AssertableApplicationContext context) {
        assertThat(context).hasNotFailed().hasSingleBean(FundsReservationPort.class);
        FundsReservationPort port = context.getBean(FundsReservationPort.class);

        assertThat(port.reserve("ACC-LOW-001", new BigDecimal("50.00"), "AED", "R1"))
                .isEqualTo(FundsReservationOutcome.NEW_HOLD);
        assertThat(port.reserve("ACC-LOW-001", new BigDecimal("0.01"), "AED", "R2"))
                .isEqualTo(FundsReservationOutcome.INSUFFICIENT);
        assertThat(outcome(context, "reserved")).isOne();
        assertThat(outcome(context, "insufficient")).isOne();
    }

    private static double outcome(AssertableApplicationContext context, String outcome) {
        return context.getBean(MeterRegistry.class)
                .get("open.finance.funds.reservation")
                .tag("outcome", outcome)
                .counter()
                .count();
    }
}
