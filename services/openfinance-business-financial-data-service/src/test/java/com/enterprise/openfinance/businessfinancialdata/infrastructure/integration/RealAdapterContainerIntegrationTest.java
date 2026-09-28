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
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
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

    @Container
    static final MongoDBContainer MONGO = new MongoDBContainer("mongo:7.0");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.2-alpine")
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void registerContainerProperties(DynamicPropertyRegistry registry) {
        // Spring Boot 4 reads spring.mongodb.uri; spring.data.mongodb.uri is no longer bound.
        registry.add("spring.mongodb.uri", MONGO::getReplicaSetUrl);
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
