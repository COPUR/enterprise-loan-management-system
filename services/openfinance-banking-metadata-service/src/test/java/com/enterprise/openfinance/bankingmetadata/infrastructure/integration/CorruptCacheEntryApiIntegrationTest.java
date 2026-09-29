package com.enterprise.openfinance.bankingmetadata.infrastructure.integration;

import com.enterprise.openfinance.bankingmetadata.infrastructure.security.SecurityTestTokenFactory;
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
 * Redis-mode API test (TC-META-005): a corrupted cached account scheme entry is a miss, so the controller still
 * answers 200 from the read model, and the unreadable key is evicted and rewritten. Lives under infrastructure/**
 * because the test source set compiles only that package (build.gradle).
 */
@Tag("integration")
@SpringBootTest(
        classes = CorruptCacheEntryApiIntegrationTest.TestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.MOCK,
        properties = {
                "spring.autoconfigure.exclude=org.springframework.boot.security.autoconfigure.actuate.web.servlet.ManagementWebSecurityAutoConfiguration",
                "openfinance.bankingmetadata.security.jwt-secret=0123456789abcdef0123456789abcdef",
                "openfinance.bankingmetadata.persistence.mode=inmemory",
                "openfinance.bankingmetadata.cache.mode=redis"
        }
)
@ActiveProfiles("test")
@AutoConfigureMockMvc
class CorruptCacheEntryApiIntegrationTest {

    private static final String ACCOUNT_PATH = "/open-finance/v1/metadata/accounts/ACC-001";
    private static final String ACCOUNT_KEY = "openfinance:bankingmetadata:account:account:CONS-META-001:ACC-001";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private StringRedisTemplate redisTemplate;

    @Test
    void shouldServeAccountSchemeMetadataFromReadModelAndEvictCorruptCacheEntry() throws Exception {
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNT_KEY)).thenReturn("{not-json");

        String accessToken = SecurityTestTokenFactory.accessToken("read_transactions read_parties read_metadata read_standing_orders");
        mockMvc.perform(get(ACCOUNT_PATH)
                        .header("Authorization", "Bearer " + accessToken)
                        .header("DPoP", SecurityTestTokenFactory.dpopProof("GET", "http://localhost" + ACCOUNT_PATH, accessToken))
                        .header("X-FAPI-Interaction-ID", "ix-bankingmetadata-corrupt-cache")
                        .header("x-fapi-financial-id", "TPP-001")
                        .header("X-Consent-ID", "CONS-META-001")
                        .accept("application/json"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-OF-Cache", "MISS"))
                .andExpect(jsonPath("$.Data.Account.AccountId").value("ACC-001"))
                .andExpect(jsonPath("$.Data.Account.SchemeName").value("IBAN"));

        verify(redisTemplate).delete(ACCOUNT_KEY);
        verify(valueOperations).set(eq(ACCOUNT_KEY), anyString(), any(Duration.class));
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration(exclude = {
            MongoAutoConfiguration.class,
            DataMongoAutoConfiguration.class,
            DataRedisAutoConfiguration.class,
            DataRedisRepositoriesAutoConfiguration.class
    })
    @ComponentScan(basePackages = {
            "com.enterprise.openfinance.bankingmetadata.application",
            "com.enterprise.openfinance.bankingmetadata.infrastructure"
    })
    static class TestApplication {
    }
}
