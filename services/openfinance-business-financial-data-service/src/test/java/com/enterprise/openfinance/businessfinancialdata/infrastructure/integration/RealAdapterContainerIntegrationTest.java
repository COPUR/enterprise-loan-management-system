package com.enterprise.openfinance.businessfinancialdata.infrastructure.integration;

import com.enterprise.openfinance.businessfinancialdata.Application;
import com.enterprise.openfinance.businessfinancialdata.domain.model.CorporateAccountListResult;
import com.enterprise.openfinance.businessfinancialdata.domain.model.CorporateAccountSnapshot;
import com.enterprise.openfinance.businessfinancialdata.domain.port.out.CorporateCachePort;
import com.enterprise.openfinance.businessfinancialdata.domain.port.out.CorporateConsentPort;
import com.enterprise.openfinance.businessfinancialdata.infrastructure.cache.RedisCorporateCacheAdapter;
import com.enterprise.openfinance.businessfinancialdata.infrastructure.persistence.MongoCorporateConsentAdapter;
import com.enterprise.openfinance.businessfinancialdata.infrastructure.persistence.mongo.document.CorporateConsentDocument;
import com.enterprise.openfinance.businessfinancialdata.infrastructure.persistence.mongo.repository.CorporateConsentMongoRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(
        classes = Application.class,
        webEnvironment = SpringBootTest.WebEnvironment.MOCK,
        properties = {
                "openfinance.businessfinancialdata.persistence.mode=mongodb",
                "openfinance.businessfinancialdata.cache.mode=redis",
                "openfinance.businessfinancialdata.security.jwt-secret=0123456789abcdef0123456789abcdef"
        }
)
@ActiveProfiles("test")
class RealAdapterContainerIntegrationTest {

    private static final int REDIS_WARM_UP_ATTEMPTS = 20;
    private static final Duration REDIS_WARM_UP_PAUSE = Duration.ofMillis(50);

    @Container
    static final MongoDBContainer MONGO = new MongoDBContainer("mongo:7.0");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.2-alpine")
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void registerContainerProperties(DynamicPropertyRegistry registry) {
        // The deployment interface (DEPLOY § 13), not a Spring key: application.yml must map it to the key Boot 4 binds.
        registry.add("OPENFINANCE_BFD_MONGODB_URI", MONGO::getReplicaSetUrl);
        registry.add("spring.data.redis.url",
                () -> "redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(6379));
    }

    @Autowired
    private CorporateConsentPort consentPort;

    @Autowired
    private CorporateCachePort cachePort;

    @Autowired
    private CorporateConsentMongoRepository consentRepository;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private MeterRegistry meterRegistry;

    @BeforeEach
    void awaitRedisConnection() throws InterruptedException {
        // Lettuce bounds the connection handshake by the 100ms command timeout (E-04), so the first
        // connection of a cold JVM on a contended host can time out. Establish the shared connection
        // with a bounded retry before any test or clean() uses Redis; the asserted timeouts stay as is.
        DataAccessException lastFailure = null;
        for (int attempt = 1; attempt <= REDIS_WARM_UP_ATTEMPTS; attempt++) {
            try (RedisConnection connection = redisTemplate.getConnectionFactory().getConnection()) {
                connection.ping();
                return;
            } catch (DataAccessException exception) {
                lastFailure = exception;
                Thread.sleep(REDIS_WARM_UP_PAUSE.toMillis());
            }
        }
        throw lastFailure;
    }

    @AfterEach
    void clean() {
        consentRepository.deleteAll();
        redisTemplate.getConnectionFactory().getConnection().serverCommands().flushAll();
    }

    @Test
    void shouldWireMongoAndRedisAdaptersInRuntimeModes() {
        assertThat(AopUtils.getTargetClass(consentPort)).isEqualTo(MongoCorporateConsentAdapter.class);
        assertThat(AopUtils.getTargetClass(cachePort)).isEqualTo(RedisCorporateCacheAdapter.class);
    }

    @Test
    void shouldReadConsentFromMongoAndRoundTripAccountsCacheInRedis() {
        consentRepository.save(new CorporateConsentDocument(
                "CONS-TC-001",
                "TPP-TC-001",
                "CORP-TC-001",
                "FULL",
                Set.of("READACCOUNTS", "READBALANCES", "READTRANSACTIONS"),
                Set.of("ACC-TC-001"),
                Instant.parse("2099-01-01T00:00:00Z")
        ));

        assertThat(consentPort.findById("CONS-TC-001"))
                .isPresent()
                .get()
                .extracting("corporateId")
                .isEqualTo("CORP-TC-001");

        CorporateAccountListResult payload = new CorporateAccountListResult(
                List.of(new CorporateAccountSnapshot(
                        "ACC-TC-001",
                        "CORP-TC-001",
                        null,
                        "AE210000000000000000000001",
                        "AED",
                        "Enabled",
                        "Current",
                        false
                )),
                false
        );

        cachePort.putAccounts("TC-CACHE-KEY", payload, Instant.now().plusSeconds(60));

        assertThat(cachePort.getAccounts("TC-CACHE-KEY", Instant.now()))
                .isPresent()
                .get()
                .extracting(result -> result.accounts().size())
                .isEqualTo(1);

        Set<String> keys = redisTemplate.keys("openfinance:businessfinancialdata:accounts:*");
        assertThat(keys).isNotNull();
        assertThat(keys).isNotEmpty();
    }

    @Test
    void shouldTreatCorruptRedisEntryAsMissAndEvictIt() {
        String corruptKey = "openfinance:businessfinancialdata:accounts:TC-CORRUPT";
        redisTemplate.opsForValue().set(corruptKey, "{not-json");

        assertThat(cachePort.getAccounts("TC-CORRUPT", Instant.now())).isEmpty();
        assertThat(redisTemplate.hasKey(corruptKey)).isFalse();
        assertThat(meterRegistry.get("openfinance_cache_fallback_total")
                .tags("cache", "accounts", "operation", "read", "reason", "deserialization")
                .counter()
                .count()).isEqualTo(1.0);

        LettuceClientConfiguration clientConfiguration =
                ((LettuceConnectionFactory) redisTemplate.getConnectionFactory()).getClientConfiguration();
        assertThat(clientConfiguration.getCommandTimeout()).isEqualTo(Duration.ofMillis(100));
        assertThat(clientConfiguration.getClientOptions())
                .hasValueSatisfying(options -> assertThat(options.getSocketOptions().getConnectTimeout())
                        .isEqualTo(Duration.ofMillis(500)));
    }
}
