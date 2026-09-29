package com.enterprise.openfinance.businessfinancialdata.infrastructure.integration;

import com.enterprise.openfinance.businessfinancialdata.Application;
import com.enterprise.openfinance.businessfinancialdata.domain.model.CorporateAccountListResult;
import com.enterprise.openfinance.businessfinancialdata.domain.model.CorporateAccountSnapshot;
import com.enterprise.openfinance.businessfinancialdata.domain.port.in.CorporateTreasuryUseCase;
import com.enterprise.openfinance.businessfinancialdata.domain.port.out.CorporateCachePort;
import com.enterprise.openfinance.businessfinancialdata.domain.query.ListCorporateAccountsQuery;
import com.enterprise.openfinance.businessfinancialdata.infrastructure.security.SecurityTestTokenFactory;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Behaviour of the packaged Redis budgets on a real Redis (HLD § 15.3 "bounded timeout and fall back", § 23.1 Redis
 * fallback tests; HLD ADR-007 "bounded timeouts"). Traffic runs through {@link SlowHandshakeProxy}, so every new
 * connection's handshake takes longer than the command budget but stays inside the connection budget. The Redis
 * location comes from {@code OPENFINANCE_BFD_REDIS_URL}, the deployment interface, and every budget from the packaged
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
                "openfinance.businessfinancialdata.persistence.mode=inmemory",
                "openfinance.businessfinancialdata.cache.mode=redis",
                "openfinance.businessfinancialdata.security.jwt-secret=0123456789abcdef0123456789abcdef"
        }
)
@ActiveProfiles("test")
@AutoConfigureMockMvc
class RedisBudgetContainerIntegrationTest {

    /** Longer than the 100 ms command budget, well inside the 1 s connection budget. */
    private static final Duration SLOW_HANDSHAKE = Duration.ofMillis(300);
    /** A stalled command must end near the command budget, far below the 1 s connection budget. */
    private static final Duration MISS_WITHIN_COMMAND_BUDGET = Duration.ofMillis(600);
    private static final String FALLBACK_METRIC = "openfinance_cache_fallback_total";
    private static final String TRANSACTIONS_PATH = "/open-finance/v1/corporate/transactions";

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.2-alpine").withExposedPorts(6379);

    private static SlowHandshakeProxy proxy;

    @DynamicPropertySource
    static void routeRedisThroughSlowHandshakeProxy(DynamicPropertyRegistry registry) {
        registry.add("OPENFINANCE_BFD_REDIS_URL", () -> "redis://127.0.0.1:" + proxy().port());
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
    private CorporateCachePort cachePort;

    @Autowired
    private CorporateTreasuryUseCase corporateTreasury;

    @Autowired
    private LettuceConnectionFactory connectionFactory;

    @Autowired
    private MeterRegistry meterRegistry;

    @Autowired
    private MockMvc mockMvc;

    @BeforeEach
    void startFromAColdConnection() {
        // The next Redis call opens a new connection, so it pays the slow handshake again.
        connectionFactory.resetConnection();
    }

    @Test
    void shouldServeTheFirstCallOfAColdClientWhenTheHandshakeIsSlowerThanTheCommandBudget() {
        CorporateAccountListResult accounts = accounts("ACC-BUDGET-COLD");
        double fallbacksBefore = fallbacks(null, null);

        cachePort.putAccounts("budget:cold", accounts, Instant.now().plusSeconds(60));

        assertThat(cachePort.getAccounts("budget:cold", Instant.now())).hasValue(accounts);
        assertThat(fallbacks(null, null) - fallbacksBefore).isZero();
    }

    @Test
    void shouldAnswerAMissWithinTheCommandBudgetWhenRedisStalls() {
        cachePort.putAccounts("budget:stall", accounts("ACC-BUDGET-STALL"), Instant.now().plusSeconds(60));
        double timeoutsBefore = fallbacks("read", "timeout");

        Optional<CorporateAccountListResult> result;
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

        CorporateAccountListResult result;
        Duration elapsed;
        pauseRedis();
        try {
            long start = System.nanoTime();
            result = corporateTreasury.listAccounts(
                    new ListCorporateAccountsQuery("CONS-TRSY-001", "TPP-001", "ix-redis-budget", true, null));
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

    /**
     * A {@code /transactions} request issues two Redis commands on the request thread: the page read and the ETag
     * write. When Redis stalls, the read times out and both the page write and the ETag write are skipped, so the whole
     * request pays one bounded command timeout (HLD § 15.3, HLD ADR-007), and still answers 200 with a fresh ETag.
     */
    @Test
    void shouldPayOneBoundedTimeoutPerTransactionsRequestWhenRedisStalls() throws Exception {
        // Warm-up outside the stall: opens the Redis connection (slow handshake) and the web request path.
        mockMvc.perform(transactionsRequest()).andExpect(status().isOk());
        double timeoutsBefore = transactionsRequestFallbacks("timeout");
        double errorsBefore = transactionsRequestFallbacks("redis_error");

        MvcResult result;
        Duration elapsed;
        pauseRedis();
        try {
            long start = System.nanoTime();
            result = mockMvc.perform(transactionsRequest()).andReturn();
            elapsed = Duration.ofNanos(System.nanoTime() - start);
        } finally {
            unpauseRedis();
        }

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getHeader("X-OF-Cache")).isEqualTo("MISS");
        assertThat(result.getResponse().getHeader("ETag")).isNotBlank();
        assertThat(elapsed).isLessThan(MISS_WITHIN_COMMAND_BUDGET);
        assertThat(transactionsRequestFallbacks("timeout") - timeoutsBefore)
                .as("Redis command timeouts across cache=transactions and cache=etag for one stalled request")
                .isEqualTo(1.0);
        assertThat(transactionsRequestFallbacks("redis_error") - errorsBefore).isZero();
    }

    /** Fallbacks with {@code reason} across the two caches a {@code /transactions} request uses. */
    private double transactionsRequestFallbacks(String reason) {
        return meterRegistry.find(FALLBACK_METRIC).tag("reason", reason).counters().stream()
                .filter(counter -> List.of("transactions", "etag").contains(counter.getId().getTag("cache")))
                .mapToDouble(Counter::count)
                .sum();
    }

    private static MockHttpServletRequestBuilder transactionsRequest() {
        String accessToken = SecurityTestTokenFactory.accessToken("read_accounts read_balances read_transactions");
        String dpopProof =
                SecurityTestTokenFactory.dpopProof("GET", "http://localhost" + TRANSACTIONS_PATH, accessToken);
        return get(TRANSACTIONS_PATH)
                .queryParam("accountId", "ACC-M-001")
                .queryParam("page", "1")
                .queryParam("pageSize", "20")
                .header("Authorization", "Bearer " + accessToken)
                .header("DPoP", dpopProof)
                .header("X-FAPI-Interaction-ID", "ix-redis-budget-transactions")
                .header("x-fapi-financial-id", "TPP-001")
                .header("X-Consent-ID", "CONS-TRSY-001")
                .accept("application/json");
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

    private static CorporateAccountListResult accounts(String accountId) {
        return new CorporateAccountListResult(List.of(new CorporateAccountSnapshot(accountId, "CORP-BUDGET", null,
                "AE210000000000000000000009", "AED", "Enabled", "Current", false)), false);
    }
}
