package com.enterprise.openfinance.paymentinitiation.infrastructure.messaging;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@Tag("unit")
class IdempotentKafkaMessageExecutorTest {

    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-08-02T10:00:00Z"), ZoneOffset.UTC);

    @Test
    void shouldRunBusinessEffectOnlyForFirstInboxClaim() {
        JdbcEventInbox inbox = mock(JdbcEventInbox.class);
        when(inbox.claim("87396a5c-3acf-41bf-a82c-c5b01a3f7d15", "payment-worker", Instant.now(CLOCK)))
                .thenReturn(true, false);
        IdempotentKafkaMessageExecutor executor = new IdempotentKafkaMessageExecutor(inbox, CLOCK);
        AtomicInteger effects = new AtomicInteger();

        assertThat(executor.execute(
                "87396a5c-3acf-41bf-a82c-c5b01a3f7d15", "payment-worker", effects::incrementAndGet))
                .isTrue();
        assertThat(executor.execute(
                "87396a5c-3acf-41bf-a82c-c5b01a3f7d15", "payment-worker", effects::incrementAndGet))
                .isFalse();
        assertThat(effects).hasValue(1);
    }
}
