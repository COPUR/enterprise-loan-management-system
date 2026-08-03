package com.enterprise.openfinance.paymentinitiation.infrastructure.observability;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("unit")
class OpenFinanceEventingMetricsTest {

    private static final Instant NOW = Instant.parse("2026-08-02T12:00:00Z");

    @Test
    void shouldRecordBoundedCommandOutcomesAndTimings() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        OpenFinanceEventingMetrics metrics = metrics(registry);

        long started = metrics.startProcessing();
        metrics.recordQueueDelay(NOW.minusSeconds(30));
        metrics.recordQueueDelay(NOW.plusSeconds(30));
        metrics.recordOutcome("processed");
        metrics.recordOutcome("processed");
        metrics.recordOutcome("duplicate");
        metrics.finishProcessing(started);

        assertThat(registry.get("open.finance.payment.execution.commands")
                .tag("outcome", "processed").counter().count()).isEqualTo(2);
        assertThat(registry.get("open.finance.payment.execution.commands")
                .tag("outcome", "duplicate").counter().count()).isOne();
        assertThat(registry.get("open.finance.payment.execution.queue.delay").timer().count()).isEqualTo(2);
        assertThat(registry.get("open.finance.payment.execution.duration").timer().count()).isOne();
    }

    @Test
    void shouldTrackActiveVirtualThreadTasksAndDecrementAfterFailure() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        OpenFinanceEventingMetrics metrics = metrics(registry);
        Runnable observedFailure = metrics.instrumentVirtualThread(() -> {
            assertThat(registry.get("open.finance.payment.execution.virtual.threads.active")
                    .gauge().value()).isOne();
            throw new IllegalStateException("expected");
        });

        assertThatThrownBy(observedFailure::run).isInstanceOf(IllegalStateException.class);
        assertThat(registry.get("open.finance.payment.execution.virtual.threads.active")
                .gauge().value()).isZero();
    }

    private static OpenFinanceEventingMetrics metrics(SimpleMeterRegistry registry) {
        return new OpenFinanceEventingMetrics(
                registry,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }
}
