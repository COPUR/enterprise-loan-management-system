package com.enterprise.openfinance.bankingmetadata.infrastructure.integration;

import com.enterprise.openfinance.bankingmetadata.Application;
import com.enterprise.openfinance.bankingmetadata.domain.model.AccountSchemeMetadata;
import com.enterprise.openfinance.bankingmetadata.domain.model.MetadataItemResult;
import com.enterprise.openfinance.bankingmetadata.domain.port.out.MetadataCachePort;
import com.enterprise.openfinance.bankingmetadata.domain.port.out.MetadataConsentPort;
import com.enterprise.openfinance.bankingmetadata.infrastructure.cache.RedisMetadataCacheAdapter;
import com.enterprise.openfinance.bankingmetadata.infrastructure.persistence.MongoMetadataConsentAdapter;
import com.enterprise.openfinance.bankingmetadata.infrastructure.persistence.mongo.document.MetadataConsentDocument;
import com.enterprise.openfinance.bankingmetadata.infrastructure.persistence.mongo.repository.MetadataConsentMongoRepository;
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
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("integration")
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(
        classes = Application.class,
        webEnvironment = SpringBootTest.WebEnvironment.MOCK,
        properties = {
                "openfinance.bankingmetadata.persistence.mode=mongodb",
                "openfinance.bankingmetadata.cache.mode=redis",
                "openfinance.bankingmetadata.security.jwt-secret=0123456789abcdef0123456789abcdef"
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
        registry.add("OPENFINANCE_BM_MONGODB_URI", MONGO::getReplicaSetUrl);
        registry.add("spring.data.redis.url",
                () -> "redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(6379));
    }

    @Autowired
    private MetadataConsentPort consentPort;

    @Autowired
    private MetadataCachePort cachePort;

    @Autowired
    private MetadataConsentMongoRepository consentRepository;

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
        assertThat(AopUtils.getTargetClass(consentPort)).isEqualTo(MongoMetadataConsentAdapter.class);
        assertThat(AopUtils.getTargetClass(cachePort)).isEqualTo(RedisMetadataCacheAdapter.class);
    }

    @Test
    void shouldReadConsentFromMongoAndRoundTripAccountCacheInRedis() {
        consentRepository.save(new MetadataConsentDocument(
                "CONS-TC-001",
                "TPP-TC-001",
                Set.of("READTRANSACTIONS", "READPARTIES", "READMETADATA", "READSTANDINGORDERS"),
                Set.of("ACC-TC-001"),
                Instant.parse("2099-01-01T00:00:00Z")
        ));

        assertThat(consentPort.findById("CONS-TC-001"))
                .isPresent()
                .get()
                .extracting("tppId")
                .isEqualTo("TPP-TC-001");

        MetadataItemResult<AccountSchemeMetadata> payload = new MetadataItemResult<>(
                new AccountSchemeMetadata("ACC-TC-001", "IBAN", "SEC-TC-001"),
                false
        );

        cachePort.putAccount("TC-CACHE-KEY", payload, Instant.now().plusSeconds(60));

        assertThat(cachePort.getAccount("TC-CACHE-KEY", Instant.now()))
                .isPresent()
                .get()
                .extracting(result -> result.item().schemeName())
                .isEqualTo("IBAN");

        Set<String> keys = redisTemplate.keys("openfinance:bankingmetadata:account:*");
        assertThat(keys).isNotNull();
        assertThat(keys).isNotEmpty();
    }

    @Test
    void shouldTreatCorruptRedisEntryAsMissAndEvictIt() {
        String corruptKey = "openfinance:bankingmetadata:account:TC-CORRUPT";
        redisTemplate.opsForValue().set(corruptKey, "{not-json");

        assertThat(cachePort.getAccount("TC-CORRUPT", Instant.now())).isEmpty();
        assertThat(redisTemplate.hasKey(corruptKey)).isFalse();
        assertThat(meterRegistry.get("openfinance_cache_fallback_total")
                .tags("cache", "account", "operation", "read", "reason", "deserialization")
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
