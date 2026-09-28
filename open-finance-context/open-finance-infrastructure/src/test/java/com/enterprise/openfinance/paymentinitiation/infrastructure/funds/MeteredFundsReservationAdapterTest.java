package com.enterprise.openfinance.paymentinitiation.infrastructure.funds;

import com.enterprise.openfinance.paymentinitiation.domain.exception.FundsReservationUnavailableException;
import com.enterprise.openfinance.paymentinitiation.domain.model.FundsReservationOutcome;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.FundsReservationPort;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Collection;

import static com.enterprise.openfinance.paymentinitiation.domain.model.FundsReservationOutcome.EXISTING_HOLD;
import static com.enterprise.openfinance.paymentinitiation.domain.model.FundsReservationOutcome.INSUFFICIENT;
import static com.enterprise.openfinance.paymentinitiation.domain.model.FundsReservationOutcome.NEW_HOLD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@org.junit.jupiter.api.Tag("unit")
class MeteredFundsReservationAdapterTest {

    private static final String METER = "open.finance.funds.reservation";

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

    @Test
    void shouldCountReservationOutcomesWithoutIdLabels() {
        FundsReservationPort simulator = new MeteredFundsReservationAdapter(new InMemoryFundsReservationAdapter(), registry);
        FundsReservationPort unavailable = new MeteredFundsReservationAdapter(new UnavailableFundsReservationAdapter(), registry);
        FundsReservationPort failingRelease = new MeteredFundsReservationAdapter(new FailingReleaseAdapter(), registry);

        simulator.reserve("ACC-LOW-001", new BigDecimal("30.00"), "AED", "REF-HELD");
        simulator.reserve("ACC-LOW-001", new BigDecimal("30.00"), "AED", "REF-HELD");
        simulator.reserve("ACC-LOW-001", new BigDecimal("100.00"), "AED", "REF-SHORT");
        simulator.release("REF-HELD");
        assertThatThrownBy(() -> unavailable.reserve("ACC-LOW-001", BigDecimal.ONE, "AED", "REF-DOWN"))
                .isInstanceOf(FundsReservationUnavailableException.class);
        assertThatThrownBy(() -> failingRelease.release("REF-STUCK"))
                .isInstanceOf(IllegalStateException.class);

        assertThat(count("reserved")).isOne();
        assertThat(count("existing")).isOne();
        assertThat(count("insufficient")).isOne();
        assertThat(count("released")).isOne();
        assertThat(count("unavailable")).isOne();
        assertThat(count("release_failed")).isOne();

        Collection<Meter> meters = registry.find(METER).meters();
        assertThat(meters).isNotEmpty().allSatisfy(meter -> {
            assertThat(meter.getId().getTags()).extracting(Tag::getKey).containsExactly("outcome");
            assertThat(meter.getId().getTag("outcome"))
                    .isIn("reserved", "existing", "insufficient", "released", "release_failed", "unavailable");
        });
        assertThat(meters)
                .flatExtracting(meter -> meter.getId().getTags())
                .extracting(Tag::getValue)
                .noneMatch(value -> value.contains("ACC-") || value.contains("REF-"));
    }

    @Test
    void shouldCountOnlyReleasesThatReturnedAHold() {
        FundsReservationPort simulator = new MeteredFundsReservationAdapter(new InMemoryFundsReservationAdapter(), registry);
        FundsReservationPort unavailable = new MeteredFundsReservationAdapter(new UnavailableFundsReservationAdapter(), registry);

        simulator.reserve("ACC-LOW-001", new BigDecimal("10.00"), "AED", "REF-ONCE");
        assertThat(simulator.release("REF-ONCE")).isTrue();
        assertThat(simulator.release("REF-ONCE")).isFalse();
        assertThat(simulator.release("REF-UNKNOWN")).isFalse();
        assertThat(unavailable.release("REF-NEVER-HELD")).isFalse();

        assertThat(count("released")).as("no-op releases are not compensations").isOne();
        assertThat(count("release_failed")).isZero();
    }

    @Test
    void shouldReturnTheDelegateOutcomeUnchanged() {
        FundsReservationPort metered = new MeteredFundsReservationAdapter(new InMemoryFundsReservationAdapter(), registry);

        assertThat(metered.reserve("ACC-LOW-001", new BigDecimal("50.00"), "AED", "R1")).isEqualTo(NEW_HOLD);
        assertThat(metered.reserve("ACC-LOW-001", new BigDecimal("50.00"), "AED", "R1")).isEqualTo(EXISTING_HOLD);
        assertThat(metered.reserve("ACC-LOW-001", new BigDecimal("0.01"), "AED", "R2")).isEqualTo(INSUFFICIENT);
        assertThat(metered.release("R1")).isTrue();
        assertThat(metered.reserve("ACC-LOW-001", new BigDecimal("0.01"), "AED", "R2")).isEqualTo(NEW_HOLD);
    }

    private double count(String outcome) {
        return registry.get(METER).tag("outcome", outcome).counter().count();
    }

    private static final class FailingReleaseAdapter implements FundsReservationPort {
        @Override
        public FundsReservationOutcome reserve(
                String debtorAccountId,
                BigDecimal amount,
                String currency,
                String reservationReference
        ) {
            return NEW_HOLD;
        }

        @Override
        public boolean release(String reservationReference) {
            throw new IllegalStateException("core banking timeout");
        }
    }
}
