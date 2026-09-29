package com.enterprise.openfinance.consentauthorization.infrastructure.scheduling;

import com.enterprise.openfinance.consentauthorization.domain.port.in.ConsentExpiryUseCase;
import com.enterprise.openfinance.consentauthorization.infrastructure.config.TenancyProperties;
import com.enterprise.openfinance.consentauthorization.infrastructure.observability.EventContextKeys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.MDC;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("unit")
@ExtendWith(OutputCaptureExtension.class)
class ConsentExpirySchedulerTest {

    private static final TenancyProperties TENANCY = new TenancyProperties("TEST-LFI");

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(ConsentSchedulingConfiguration.class, ConsentExpiryScheduler.class)
            .withBean(ConsentExpiryUseCase.class, () -> () -> false)
            .withBean(TenancyProperties.class, () -> TENANCY);

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void stopsWhenNothingDueAndBoundsIterations() {
        AtomicInteger calls = new AtomicInteger();
        ConsentExpiryUseCase threeDue = () -> calls.incrementAndGet() <= 3;

        assertThat(new ConsentExpiryScheduler(threeDue, TENANCY, 500).sweep()).isEqualTo(3);
        assertThat(calls).as("the fourth call finds nothing due and ends the run").hasValue(4);

        calls.set(0);
        ConsentExpiryUseCase alwaysDue = () -> calls.incrementAndGet() > 0;

        assertThat(new ConsentExpiryScheduler(alwaysDue, TENANCY, 5).sweep()).isEqualTo(5);
        assertThat(calls).as("max-per-run bounds the run; the next run continues").hasValue(5);
    }

    @Test
    void setsTenantAndCorrelationMdcAndRestoresIt() {
        MDC.put(EventContextKeys.CORRELATION_ID, "request-correlation");
        MDC.put(EventContextKeys.CAUSATION_ID, "request-causation");
        MDC.put("unrelated", "kept");
        Map<String, String> before = MDC.getCopyOfContextMap();
        List<Map<String, String>> seen = new ArrayList<>();
        ConsentExpiryUseCase twoDue = () -> {
            seen.add(MDC.getCopyOfContextMap());
            return seen.size() <= 2;
        };

        new ConsentExpiryScheduler(twoDue, TENANCY, 500).sweep();

        assertThat(seen).hasSize(3).allSatisfy(context -> {
            assertThat(context)
                    .containsEntry(EventContextKeys.TENANT_ID, "TEST-LFI")
                    .containsEntry("unrelated", "kept")
                    .doesNotContainKeys(EventContextKeys.CAUSATION_ID, EventContextKeys.TRACEPARENT);
            assertThat(UUID.fromString(context.get(EventContextKeys.CORRELATION_ID))).isNotNull();
        });
        assertThat(seen).extracting(context -> context.get(EventContextKeys.CORRELATION_ID))
                .as("one system correlation id per run, never the request's")
                .containsOnly(seen.get(0).get(EventContextKeys.CORRELATION_ID))
                .doesNotContain("request-correlation");
        assertThat(MDC.getCopyOfContextMap()).isEqualTo(before);

        MDC.clear();
        new ConsentExpiryScheduler(() -> false, TENANCY, 500).sweep();
        assertThat(MDC.getCopyOfContextMap()).as("a run on a clean thread leaves nothing behind").isNullOrEmpty();
    }

    @Test
    void failureEndsTheRunWithoutIdsInTheLogAndTheNextRunRetries(CapturedOutput output) {
        AtomicInteger calls = new AtomicInteger();
        ConsentExpiryUseCase failsOnThird = () -> {
            if (calls.incrementAndGet() == 3) {
                throw new IllegalStateException("could not expire CONSENT-4F2A for CUST-SECRET-7");
            }
            return true;
        };
        ConsentExpiryScheduler scheduler = new ConsentExpiryScheduler(failsOnThird, TENANCY, 500);

        assertThat(scheduler.sweep()).isEqualTo(2);
        assertThat(MDC.getCopyOfContextMap()).isNullOrEmpty();
        assertThat(output).contains("IllegalStateException").doesNotContain("CONSENT-4F2A", "CUST-SECRET-7");

        assertThat(scheduler.sweep()).as("the next run starts again").isEqualTo(500);
    }

    @Test
    void rejectsNonPositiveMaxPerRun() {
        assertThatThrownBy(() -> new ConsentExpiryScheduler(() -> false, TENANCY, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("max-per-run");
    }

    @Test
    void schedulesTheSweepByDefaultWithTheConfiguredInterval() {
        contextRunner
                .withPropertyValues("openfinance.consent.expiry-sweep.interval=PT2M")
                .run(context -> {
                    assertThat(context).hasSingleBean(ConsentExpiryScheduler.class);
                    assertThat(context.getBean(ScheduledTaskHolder.class).getScheduledTasks())
                            .singleElement()
                            .satisfies(scheduled -> assertThat(scheduled.getTask())
                                    .isInstanceOfSatisfying(FixedDelayTask.class, task ->
                                            assertThat(task.getIntervalDuration()).isEqualTo(Duration.ofMinutes(2))));
                });
    }

    @Test
    void noSweepWhenDisabled() {
        contextRunner
                .withPropertyValues("openfinance.consent.expiry-sweep.enabled=false")
                .run(context -> {
                    assertThat(context).doesNotHaveBean(ConsentExpiryScheduler.class);
                    assertThat(context).doesNotHaveBean(ScheduledTaskHolder.class);
                });
    }
}
