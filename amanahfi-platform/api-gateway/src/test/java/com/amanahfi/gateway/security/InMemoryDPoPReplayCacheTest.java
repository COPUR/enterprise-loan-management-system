package com.amanahfi.gateway.security;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link InMemoryDPoPReplayCache} covering TTL expiry,
 * concurrency safety, key isolation, capacity eviction, and invalid inputs.
 */
class InMemoryDPoPReplayCacheTest {

    @Test
    void rejectsInvalidConstructorCapacityAndInvalidInputs() {
        assertThatThrownBy(() -> new InMemoryDPoPReplayCache(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new InMemoryDPoPReplayCache(-5))
                .isInstanceOf(IllegalArgumentException.class);

        InMemoryDPoPReplayCache cache = new InMemoryDPoPReplayCache(10);
        Instant now = Instant.parse("2026-12-24T12:00:00Z");

        assertThat(cache.markIfUnused(null, "jti-1", Duration.ofSeconds(60), now)).isFalse();
        assertThat(cache.markIfUnused("   ", "jti-1", Duration.ofSeconds(60), now)).isFalse();
        assertThat(cache.markIfUnused("jkt-1", null, Duration.ofSeconds(60), now)).isFalse();
        assertThat(cache.markIfUnused("jkt-1", "   ", Duration.ofSeconds(60), now)).isFalse();
        assertThat(cache.markIfUnused("jkt-1", "jti-1", null, now)).isFalse();
        assertThat(cache.markIfUnused("jkt-1", "jti-1", Duration.ZERO, now)).isFalse();
        assertThat(cache.markIfUnused("jkt-1", "jti-1", Duration.ofSeconds(-1), now)).isFalse();
        assertThat(cache.markIfUnused("jkt-1", "jti-1", Duration.ofSeconds(60), null)).isFalse();
        assertThat(cache.size()).isZero();
    }

    @Test
    void rejectsReplayWithinTtlAndAllowsAgainAtExactExpiryBoundary() {
        InMemoryDPoPReplayCache cache = new InMemoryDPoPReplayCache(100);
        Instant t0 = Instant.parse("2026-12-24T12:00:00Z");
        Duration ttl = Duration.ofSeconds(330);

        assertThat(cache.markIfUnused("jkt-a", "jti-1", ttl, t0)).isTrue();
        assertThat(cache.markIfUnused("jkt-a", "jti-1", ttl, t0)).isFalse();
        assertThat(cache.markIfUnused("jkt-a", "jti-1", ttl, t0.plus(ttl).minusMillis(1))).isFalse();

        // At exact expiry (now == expiresAt), entry is no longer active
        assertThat(cache.markIfUnused("jkt-a", "jti-1", ttl, t0.plus(ttl))).isTrue();
        // Immediately replayed again after re-insertion must be rejected
        assertThat(cache.markIfUnused("jkt-a", "jti-1", ttl, t0.plus(ttl).plusSeconds(1))).isFalse();
    }

    @Test
    void isolatesSameJtiAcrossDifferentKeyThumbprints() {
        InMemoryDPoPReplayCache cache = new InMemoryDPoPReplayCache(100);
        Instant now = Instant.parse("2026-12-24T12:00:00Z");
        Duration ttl = Duration.ofSeconds(60);

        assertThat(cache.markIfUnused("jkt-a", "shared-jti", ttl, now)).isTrue();
        assertThat(cache.markIfUnused("jkt-b", "shared-jti", ttl, now)).isTrue();
        assertThat(cache.markIfUnused("jkt-a", "shared-jti", ttl, now)).isFalse();
        assertThat(cache.markIfUnused("jkt-b", "shared-jti", ttl, now)).isFalse();
    }

    @Test
    void allowsExactlyOneWinnerUnderConcurrentReplayRace() throws Exception {
        int threads = 32;
        InMemoryDPoPReplayCache cache = new InMemoryDPoPReplayCache(1000);
        Instant now = Instant.parse("2026-12-24T12:00:00Z");
        Duration ttl = Duration.ofSeconds(300);

        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Callable<Boolean>> tasks = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                tasks.add(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    return cache.markIfUnused("jkt-race", "jti-race-001", ttl, now);
                });
            }

            List<Future<Boolean>> futures = new ArrayList<>();
            for (Callable<Boolean> task : tasks) {
                futures.add(pool.submit(task));
            }

            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            long acceptedCount = 0;
            for (Future<Boolean> future : futures) {
                if (Boolean.TRUE.equals(future.get(5, TimeUnit.SECONDS))) {
                    acceptedCount++;
                }
            }
            assertThat(acceptedCount).isEqualTo(1L);
            assertThat(cache.size()).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void evictsExpiredFirstAndThenOldestWhenMaxCapacityReached() {
        InMemoryDPoPReplayCache cache = new InMemoryDPoPReplayCache(2);
        Instant t0 = Instant.parse("2026-12-24T12:00:00Z");

        assertThat(cache.markIfUnused("jkt", "jti-1", Duration.ofSeconds(10), t0)).isTrue();
        assertThat(cache.markIfUnused("jkt", "jti-2", Duration.ofSeconds(60), t0)).isTrue();
        assertThat(cache.size()).isEqualTo(2);

        // At t0 + 15s, jti-1 is expired and should be evicted before inserting jti-3
        assertThat(cache.markIfUnused("jkt", "jti-3", Duration.ofSeconds(60), t0.plusSeconds(15))).isTrue();
        assertThat(cache.size()).isEqualTo(2);
        assertThat(cache.markIfUnused("jkt", "jti-2", Duration.ofSeconds(60), t0.plusSeconds(15))).isFalse();

        // Now both jti-2 (expires t0+60) and jti-3 (expires t0+75) are active; inserting jti-4 evicts oldest (jti-2)
        assertThat(cache.markIfUnused("jkt", "jti-4", Duration.ofSeconds(60), t0.plusSeconds(20))).isTrue();
        assertThat(cache.size()).isEqualTo(2);
        assertThat(cache.markIfUnused("jkt", "jti-3", Duration.ofSeconds(60), t0.plusSeconds(20))).isFalse();
    }
}
