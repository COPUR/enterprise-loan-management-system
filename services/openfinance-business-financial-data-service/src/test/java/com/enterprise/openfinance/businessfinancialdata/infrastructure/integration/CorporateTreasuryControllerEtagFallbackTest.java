package com.enterprise.openfinance.businessfinancialdata.infrastructure.integration;

import com.enterprise.openfinance.businessfinancialdata.infrastructure.security.SecurityTestTokenFactory;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.data.mongodb.autoconfigure.DataMongoAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisRepositoriesAutoConfiguration;
import org.springframework.boot.mongodb.autoconfigure.MongoAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Redis-mode API test with failing Redis commands: the transactions endpoint still answers from the read model with an
 * ETag computed from the response, and a matching If-None-Match still yields 304 (no ETag cache needed). After a page
 * read that Redis could not serve, neither the page write nor the ETag write reaches Redis, so a request pays one Redis
 * failure (HLD § 15.3 bounded timeout and fall back; HLD ADR-007).
 */
@Tag("integration")
@SpringBootTest(
        classes = CorporateTreasuryControllerEtagFallbackTest.TestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.MOCK,
        properties = {
                "spring.autoconfigure.exclude=org.springframework.boot.security.autoconfigure.actuate.web.servlet.ManagementWebSecurityAutoConfiguration",
                "openfinance.businessfinancialdata.security.jwt-secret=0123456789abcdef0123456789abcdef",
                "openfinance.businessfinancialdata.persistence.mode=inmemory",
                "openfinance.businessfinancialdata.cache.mode=redis"
        }
)
@ActiveProfiles("test")
@AutoConfigureMockMvc
class CorporateTreasuryControllerEtagFallbackTest {

    private static final String TRANSACTIONS_PATH = "/open-finance/v1/corporate/transactions";
    /** The XD-18 metric contract read by the OpenFinanceReadCacheFallbackSurge alert; hard-coded so a rename fails here. */
    private static final String FALLBACK_METRIC = "openfinance_cache_fallback_total";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MeterRegistry meterRegistry;

    @MockitoBean
    private StringRedisTemplate redisTemplate;

    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> valueOperations = mock(ValueOperations.class);

    @BeforeEach
    void simulateRedisOutage() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(anyString())).thenThrow(new RedisConnectionFailureException("simulated outage"));
        doThrow(new RedisConnectionFailureException("simulated outage"))
                .when(valueOperations).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void shouldReturnFullResponseWithFreshEtagWhenRedisIsUnavailable() throws Exception {
        double readFailuresBefore = fallbacks("transactions", "read", "redis_error");
        double writeFallbacksBefore = writeFallbacks();

        MvcResult first = mockMvc.perform(transactionsRequest())
                .andExpect(status().isOk())
                .andExpect(header().exists("ETag"))
                .andExpect(header().string("X-OF-Cache", "MISS"))
                .andExpect(jsonPath("$.Data.Transaction[0].TransactionCode").exists())
                .andReturn();

        String etag = first.getResponse().getHeader("ETag");

        mockMvc.perform(transactionsRequest().header("If-None-Match", etag))
                .andExpect(status().isNotModified())
                .andExpect(header().string("ETag", etag));

        assertThat(fallbacks("transactions", "read", "redis_error") - readFailuresBefore).isEqualTo(2.0);
        // The page read failed, so the page write and the ETag write are skipped: one Redis failure per request.
        verify(valueOperations, never()).set(anyString(), anyString(), any(Duration.class));
        assertThat(writeFallbacks() - writeFallbacksBefore).isZero();
    }

    @Test
    void shouldStillAnswerWithFreshEtagWhenOnlyTheEtagWriteFails() throws Exception {
        doReturn(null).when(valueOperations).get(anyString());
        double etagWriteFailuresBefore = fallbacks("etag", "write", "redis_error");
        double readFallbacksBefore = readFallbacks();

        mockMvc.perform(transactionsRequest())
                .andExpect(status().isOk())
                .andExpect(header().exists("ETag"))
                .andExpect(header().string("X-OF-Cache", "MISS"));

        assertThat(fallbacks("etag", "write", "redis_error") - etagWriteFailuresBefore).isEqualTo(1.0);
        assertThat(readFallbacks() - readFallbacksBefore).isZero();
    }

    private double writeFallbacks() {
        return operationFallbacks("write");
    }

    private double readFallbacks() {
        return operationFallbacks("read");
    }

    private double operationFallbacks(String operation) {
        return meterRegistry.find(FALLBACK_METRIC).tag("operation", operation).counters().stream()
                .mapToDouble(Counter::count)
                .sum();
    }

    private double fallbacks(String cache, String operation, String reason) {
        var counter = meterRegistry.find(FALLBACK_METRIC)
                .tags("cache", cache, "operation", operation, "reason", reason)
                .counter();
        return counter == null ? 0.0 : counter.count();
    }

    private static MockHttpServletRequestBuilder transactionsRequest() {
        String accessToken = SecurityTestTokenFactory.accessToken("read_accounts read_balances read_transactions");
        String dpopProof = SecurityTestTokenFactory.dpopProof("GET", "http://localhost" + TRANSACTIONS_PATH, accessToken);
        return get(TRANSACTIONS_PATH)
                .queryParam("accountId", "ACC-M-001")
                .queryParam("page", "1")
                .queryParam("pageSize", "20")
                .header("Authorization", "Bearer " + accessToken)
                .header("DPoP", dpopProof)
                .header("X-FAPI-Interaction-ID", "ix-businessfinancialdata-etag-fallback")
                .header("x-fapi-financial-id", "TPP-001")
                .header("X-Consent-ID", "CONS-TRSY-001")
                .accept("application/json");
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration(exclude = {
            MongoAutoConfiguration.class,
            DataMongoAutoConfiguration.class,
            DataRedisAutoConfiguration.class,
            DataRedisRepositoriesAutoConfiguration.class
    })
    @ComponentScan(basePackages = {
            "com.enterprise.openfinance.businessfinancialdata.application",
            "com.enterprise.openfinance.businessfinancialdata.infrastructure"
    })
    static class TestApplication {
    }
}
