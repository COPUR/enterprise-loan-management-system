package com.enterprise.openfinance.personalfinancialdata.infrastructure.integration;

import com.enterprise.openfinance.personalfinancialdata.Application;
import com.enterprise.openfinance.personalfinancialdata.domain.model.AccountListResult;
import com.enterprise.openfinance.personalfinancialdata.domain.model.AccountSnapshot;
import com.enterprise.openfinance.personalfinancialdata.domain.port.in.AccountInformationUseCase;
import com.enterprise.openfinance.personalfinancialdata.domain.port.out.AisCachePort;
import com.enterprise.openfinance.personalfinancialdata.domain.query.ListAccountsQuery;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Behaviour of the packaged Redis budgets on a real Redis (HLD § 15.3 "bounded timeout and fall back", § 23.1 Redis
 * fallback tests; HLD ADR-007 "bounded timeouts"). Traffic runs through {@link SlowHandshakeProxy}, so every new
 * connection's handshake takes longer than the command budget but stays inside the connection budget. The Redis
 * location comes from {@code OPENFINANCE_PFD_REDIS_URL}, the deployment interface, and every budget from the packaged
 * {@code application.yml}.
 */
@Tag("integration")
@ExtendWith(RequireDockerInCi.class)
@Testcontainers
@SpringBootTest(
        classes = Application.class,
        webEnvironment = SpringBootTest.WebEnvironment.MOCK,
        properties = {
                "spring.autoconfigure.exclude="
                        + "org.springframework.boot.mongodb.autoconfigure.MongoAutoConfiguration,"
                        + "org.springframework.boot.data.mongodb.autoconfigure.DataMongoAutoConfiguration,"
                        + "org.springframework.boot.data.mongodb.autoconfigure.DataMongoRepositoriesAutoConfiguration",
                "openfinance.personalfinancialdata.persistence.mode=inmemory",
                "openfinance.personalfinancialdata.cache.mode=redis",
                "openfinance.personalfinancialdata.security.jwt-secret=0123456789abcdef0123456789abcdef"
        }
)
@ActiveProfiles("test")
class RedisBudgetContainerIntegrationTest {

    /** Longer than the 100 ms command budget, well inside the 1 s connection budget. */
    private static final Duration SLOW_HANDSHAKE = Duration.ofMillis(300);
    /** A stalled command must end near the command budget, far below the 1 s connection budget. */
    private static final Duration MISS_WITHIN_COMMAND_BUDGET = Duration.ofMillis(600);
    private static final String FALLBACK_METRIC = "openfinance_cache_fallback_total";

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.2-alpine").withExposedPorts(6379);

    private static SlowHandshakeProxy proxy;

    @DynamicPropertySource
    static void routeRedisThroughSlowHandshakeProxy(DynamicPropertyRegistry registry) {
        registry.add("OPENFINANCE_PFD_REDIS_URL", () -> "redis://127.0.0.1:" + proxy().port());
    }

    private static synchronized SlowHandshakeProxy proxy() {
        if (proxy == null) {
            try {
                proxy = new SlowHandshakeProxy(REDIS.getHost(), REDIS.getMappedPort(6379), SLOW_HANDSHAKE);
            } catch (IOException exception) {
                throw new UncheckedIOException(exception);
            }
        }
        return proxy;
    }

    @AfterAll
    static void stopProxy() throws IOException {
        if (proxy != null) {
            proxy.close();
        }
    }

    @Autowired
    private AisCachePort cachePort;

    @Autowired
    private AccountInformationUseCase accountInformation;

    @Autowired
    private LettuceConnectionFactory connectionFactory;

    @Autowired
    private MeterRegistry meterRegistry;

    @BeforeEach
    void startFromAColdConnection() {
        // The next Redis call opens a new connection, so it pays the slow handshake again.
        connectionFactory.resetConnection();
    }

    @Test
    void shouldServeTheFirstCallOfAColdClientWhenTheHandshakeIsSlowerThanTheCommandBudget() {
        List<AccountSnapshot> accounts = List.of(account("ACC-BUDGET-COLD"));
        double fallbacksBefore = fallbacks(null, null);

        cachePort.putAccounts("budget:cold", accounts, Instant.now().plusSeconds(60));

        assertThat(cachePort.getAccounts("budget:cold", Instant.now())).hasValue(accounts);
        assertThat(fallbacks(null, null) - fallbacksBefore).isZero();
    }

    @Test
    void shouldAnswerAMissWithinTheCommandBudgetWhenRedisStalls() {
        cachePort.putAccounts("budget:stall", List.of(account("ACC-BUDGET-STALL")), Instant.now().plusSeconds(60));
        double timeoutsBefore = fallbacks("read", "timeout");

        Optional<List<AccountSnapshot>> result;
        Duration elapsed;
        pauseRedis();
        try {
            long start = System.nanoTime();
            result = cachePort.getAccounts("budget:stall", Instant.now());
            elapsed = Duration.ofNanos(System.nanoTime() - start);
        } finally {
            unpauseRedis();
        }

        assertThat(result).isEmpty();
        assertThat(elapsed).isLessThan(MISS_WITHIN_COMMAND_BUDGET);
        assertThat(fallbacks("read", "timeout") - timeoutsBefore).isEqualTo(1.0);
    }

    @Test
    void shouldPayOneBoundedTimeoutPerMissWhenRedisStallsDuringARead() {
        assertThat(cachePort.getAccounts("budget:warm-up", Instant.now())).isEmpty();
        double timeoutsBefore = fallbacks("read", "timeout");
        double writeFallbacksBefore = fallbacks("write", null);

        AccountListResult result;
        Duration elapsed;
        pauseRedis();
        try {
            long start = System.nanoTime();
            result = accountInformation.listAccounts(new ListAccountsQuery("CONS-AIS-001", "TPP-001", "ix-redis-budget"));
            elapsed = Duration.ofNanos(System.nanoTime() - start);
        } finally {
            unpauseRedis();
        }

        assertThat(result.cacheHit()).isFalse();
        assertThat(result.accounts()).isNotEmpty();
        assertThat(elapsed).isLessThan(MISS_WITHIN_COMMAND_BUDGET);
        assertThat(fallbacks("read", "timeout") - timeoutsBefore).isEqualTo(1.0);
        assertThat(fallbacks("write", null) - writeFallbacksBefore).isZero();
    }

    private double fallbacks(String operation, String reason) {
        var search = meterRegistry.find(FALLBACK_METRIC).tag("cache", "accounts");
        if (operation != null) {
            search = search.tag("operation", operation);
        }
        if (reason != null) {
            search = search.tag("reason", reason);
        }
        return search.counters().stream().mapToDouble(Counter::count).sum();
    }

    private static void pauseRedis() {
        REDIS.getDockerClient().pauseContainerCmd(REDIS.getContainerId()).exec();
    }

    private static void unpauseRedis() {
        REDIS.getDockerClient().unpauseContainerCmd(REDIS.getContainerId()).exec();
    }

    private static AccountSnapshot account(String accountId) {
        return new AccountSnapshot(accountId, "PSU-BUDGET", "AE210000000000000000000009", "AED", "Current", "Enabled",
                "IBAN", "Budget Account");
    }
}
