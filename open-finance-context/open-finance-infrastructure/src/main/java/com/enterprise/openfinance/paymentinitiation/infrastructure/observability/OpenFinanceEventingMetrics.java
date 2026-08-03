package com.enterprise.openfinance.paymentinitiation.infrastructure.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public class OpenFinanceEventingMetrics {

    private static final String COMMANDS = "open.finance.payment.execution.commands";

    private final Clock clock;
    private final MeterRegistry registry;
    private final Timer processingDuration;
    private final Timer queueDelay;
    private final AtomicInteger activeVirtualThreads = new AtomicInteger();
    private final Map<String, Counter> outcomes = new ConcurrentHashMap<>();

    public OpenFinanceEventingMetrics(MeterRegistry registry, Clock clock) {
        this.registry = registry;
        this.clock = clock;
        this.processingDuration = Timer.builder("open.finance.payment.execution.duration")
                .description("Payment execution command handler duration")
                .publishPercentileHistogram()
                .register(registry);
        this.queueDelay = Timer.builder("open.finance.payment.execution.queue.delay")
                .description("Time between command creation and consumer handling")
                .publishPercentileHistogram()
                .register(registry);
        Gauge.builder(
                        "open.finance.payment.execution.virtual.threads.active",
                        activeVirtualThreads,
                        AtomicInteger::get
                )
                .description("Active virtual threads executing payment Kafka listener tasks")
                .register(registry);
    }

    public long startProcessing() {
        return System.nanoTime();
    }

    public void finishProcessing(long startedNanos) {
        processingDuration.record(System.nanoTime() - startedNanos, java.util.concurrent.TimeUnit.NANOSECONDS);
    }

    public void recordQueueDelay(Instant commandCreatedAt) {
        Duration delay = Duration.between(commandCreatedAt, Instant.now(clock));
        queueDelay.record(delay.isNegative() ? Duration.ZERO : delay);
    }

    public void recordOutcome(String outcome) {
        outcomes.computeIfAbsent(outcome, value -> Counter.builder(COMMANDS)
                        .description("Payment execution command outcomes")
                        .tag("outcome", value)
                        .register(registry))
                .increment();
    }

    public Runnable instrumentVirtualThread(Runnable task) {
        return () -> {
            activeVirtualThreads.incrementAndGet();
            try {
                task.run();
            } finally {
                activeVirtualThreads.decrementAndGet();
            }
        };
    }
}
