package com.enterprise.openfinance.personalfinancialdata.infrastructure.integration;

import com.enterprise.openfinance.personalfinancialdata.infrastructure.security.SecurityTestTokenFactory;
import org.hamcrest.Matchers;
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
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Redis-mode API test (TC-AIS-005): a corrupted cached account list is a miss, so the controller still answers 200
 * from the read model, and the unreadable key is evicted and rewritten.
 */
@Tag("integration")
@SpringBootTest(
        classes = CorruptCacheEntryApiIntegrationTest.TestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.MOCK,
        properties = {
                "spring.autoconfigure.exclude=org.springframework.boot.security.autoconfigure.actuate.web.servlet.ManagementWebSecurityAutoConfiguration",
                "openfinance.personalfinancialdata.security.jwt-secret=0123456789abcdef0123456789abcdef",
                "openfinance.personalfinancialdata.persistence.mode=inmemory",
                "openfinance.personalfinancialdata.cache.mode=redis"
        }
)
@ActiveProfiles("test")
@AutoConfigureMockMvc
class CorruptCacheEntryApiIntegrationTest {

    private static final String ACCOUNTS_PATH = "/open-finance/v1/accounts";
    private static final String ACCOUNTS_KEY = "openfinance:personalfinancialdata:accounts:accounts:CONS-AIS-001:TPP-001";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private StringRedisTemplate redisTemplate;

    @Test
    void shouldServeAccountsFromReadModelAndEvictCorruptCacheEntry() throws Exception {
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNTS_KEY)).thenReturn("{not-json");

        String accessToken = SecurityTestTokenFactory.accessToken("read_accounts read_balances read_transactions");
        mockMvc.perform(get(ACCOUNTS_PATH)
                        .header("Authorization", "Bearer " + accessToken)
                        .header("DPoP", SecurityTestTokenFactory.dpopProof("GET", "http://localhost" + ACCOUNTS_PATH, accessToken))
                        .header("X-FAPI-Interaction-ID", "ix-personalfinancialdata-corrupt-cache")
                        .header("x-fapi-financial-id", "TPP-001")
                        .header("X-Consent-ID", "CONS-AIS-001")
                        .accept("application/json"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-OF-Cache", "MISS"))
                .andExpect(jsonPath("$.Data.Account[*].AccountId", Matchers.containsInAnyOrder("ACC-001", "ACC-002")))
                .andExpect(jsonPath("$.Data.Account[0].Currency").value("AED"));

        verify(redisTemplate).delete(ACCOUNTS_KEY);
        verify(valueOperations).set(eq(ACCOUNTS_KEY), anyString(), any(Duration.class));
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration(exclude = {
            MongoAutoConfiguration.class,
            DataMongoAutoConfiguration.class,
            DataRedisAutoConfiguration.class,
            DataRedisRepositoriesAutoConfiguration.class
    })
    @ComponentScan(basePackages = {
            "com.enterprise.openfinance.personalfinancialdata.application",
            "com.enterprise.openfinance.personalfinancialdata.infrastructure"
    })
    static class TestApplication {
    }
}
