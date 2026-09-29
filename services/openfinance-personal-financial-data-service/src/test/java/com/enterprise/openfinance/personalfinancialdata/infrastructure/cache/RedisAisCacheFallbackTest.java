package com.enterprise.openfinance.personalfinancialdata.infrastructure.cache;

import com.enterprise.openfinance.personalfinancialdata.application.AccountInformationService;
import com.enterprise.openfinance.personalfinancialdata.domain.model.AccountListResult;
import com.enterprise.openfinance.personalfinancialdata.domain.model.AccountSnapshot;
import com.enterprise.openfinance.personalfinancialdata.domain.model.AisConsentContext;
import com.enterprise.openfinance.personalfinancialdata.domain.model.AisSettings;
import com.enterprise.openfinance.personalfinancialdata.domain.model.BalanceListResult;
import com.enterprise.openfinance.personalfinancialdata.domain.model.BalanceSnapshot;
import com.enterprise.openfinance.personalfinancialdata.domain.port.out.AccountReadPort;
import com.enterprise.openfinance.personalfinancialdata.domain.port.out.AisConsentPort;
import com.enterprise.openfinance.personalfinancialdata.domain.port.out.BalanceReadPort;
import com.enterprise.openfinance.personalfinancialdata.domain.port.out.TransactionReadPort;
import com.enterprise.openfinance.personalfinancialdata.domain.query.GetBalancesQuery;
import com.enterprise.openfinance.personalfinancialdata.domain.query.ListAccountsQuery;
import com.enterprise.openfinance.personalfinancialdata.infrastructure.config.AisCacheProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Sociable test: the real application service over the real Redis adapter, with only Redis and the read ports
 * doubled. It proves that an unreadable cache entry is served from the read model instead of failing the read.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
class RedisAisCacheFallbackTest {

    private static final String ACCOUNTS_KEY = "openfinance:personalfinancialdata:accounts:accounts:CONS-AIS-001:TPP-001";
    private static final String BALANCES_KEY = "openfinance:personalfinancialdata:balances:balances:CONS-AIS-001:ACC-001";

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private AisConsentPort consentPort;

    @Mock
    private AccountReadPort accountReadPort;

    @Mock
    private BalanceReadPort balanceReadPort;

    @Mock
    private TransactionReadPort transactionReadPort;

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

    private AccountInformationService service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-02-09T10:15:30Z"), ZoneOffset.UTC);
        RedisAisCacheAdapter cacheAdapter = new RedisAisCacheAdapter(
                redisTemplate,
                JsonMapper.builder().findAndAddModules().build(),
                new AisCacheProperties(),
                clock,
                registry
        );
        service = new AccountInformationService(
                consentPort,
                accountReadPort,
                balanceReadPort,
                transactionReadPort,
                cacheAdapter,
                new AisSettings(Duration.ofSeconds(30), 100, 100),
                clock
        );
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(consentPort.findById("CONS-AIS-001")).thenReturn(Optional.of(fullConsent()));
    }

    @Test
    void shouldServeAccountsFromReadModelAndRewriteCacheWhenCachedEntryIsUnreadable() {
        when(valueOperations.get(ACCOUNTS_KEY)).thenReturn("{not-json");
        when(accountReadPort.findByPsuId("PSU-001")).thenReturn(List.of(account("ACC-001"), account("ACC-002")));

        AccountListResult result = service.listAccounts(new ListAccountsQuery("CONS-AIS-001", "TPP-001", "ix-1"));

        assertThat(result.cacheHit()).isFalse();
        assertThat(result.accounts()).extracting(AccountSnapshot::accountId).containsExactly("ACC-001", "ACC-002");
        InOrder inOrder = inOrder(redisTemplate, valueOperations);
        inOrder.verify(redisTemplate).delete(ACCOUNTS_KEY);
        inOrder.verify(valueOperations).set(eq(ACCOUNTS_KEY), startsWith("["), eq(Duration.ofSeconds(30)));
    }

    @Test
    void shouldServeBalancesFromReadModelWhenCachedEntryIsUnreadable() {
        when(valueOperations.get(BALANCES_KEY)).thenReturn("{not-json");
        when(balanceReadPort.findByAccountId("ACC-001")).thenReturn(List.of(new BalanceSnapshot(
                "ACC-001",
                "InterimBooked",
                new BigDecimal("125.50"),
                "AED",
                Instant.parse("2026-02-09T10:00:00Z")
        )));

        BalanceListResult result = service.getBalances(new GetBalancesQuery("CONS-AIS-001", "TPP-001", "ACC-001", "ix-2"));

        assertThat(result.cacheHit()).isFalse();
        assertThat(result.balances()).hasSize(1);
        verify(redisTemplate).delete(BALANCES_KEY);
    }

    @Test
    void shouldServeFromReadModelWithOneRedisFailurePerMissWhenRedisIsUnavailable() {
        when(valueOperations.get(ACCOUNTS_KEY)).thenThrow(new RedisConnectionFailureException("simulated outage"));
        when(accountReadPort.findByPsuId("PSU-001")).thenReturn(List.of(account("ACC-001"), account("ACC-002")));

        AccountListResult result = service.listAccounts(new ListAccountsQuery("CONS-AIS-001", "TPP-001", "ix-3"));

        assertThat(result.cacheHit()).isFalse();
        assertThat(result.accounts()).extracting(AccountSnapshot::accountId).containsExactly("ACC-001", "ACC-002");
        verify(redisTemplate, never()).delete(anyString());
        // The write after a read Redis could not serve is skipped, so a miss pays one bounded timeout, not two.
        verify(valueOperations, never()).set(anyString(), anyString(), any(Duration.class));
        assertThat(registry.find("openfinance_cache_fallback_total").counters())
                .singleElement()
                .satisfies(counter -> assertThat(counter.getId().getTag("operation")).isEqualTo("read"));
    }

    private static AisConsentContext fullConsent() {
        return new AisConsentContext(
                "CONS-AIS-001",
                "TPP-001",
                "PSU-001",
                Set.of("READACCOUNTS", "READBALANCES", "READTRANSACTIONS"),
                Set.of("ACC-001", "ACC-002"),
                Instant.parse("2099-01-01T00:00:00Z")
        );
    }

    private static AccountSnapshot account(String accountId) {
        return new AccountSnapshot(
                accountId,
                "PSU-001",
                "AE210001000000123456789",
                "AED",
                "Current",
                "Enabled",
                "IBAN",
                "Primary"
        );
    }
}
