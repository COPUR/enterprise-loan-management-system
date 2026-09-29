package com.enterprise.openfinance.businessfinancialdata.infrastructure.cache;

import com.enterprise.openfinance.businessfinancialdata.application.CorporateTreasuryService;
import com.enterprise.openfinance.businessfinancialdata.domain.exception.ResourceNotFoundException;
import com.enterprise.openfinance.businessfinancialdata.domain.model.CorporateAccountListResult;
import com.enterprise.openfinance.businessfinancialdata.domain.model.CorporateAccountSnapshot;
import com.enterprise.openfinance.businessfinancialdata.domain.model.CorporateConsentContext;
import com.enterprise.openfinance.businessfinancialdata.domain.model.CorporateTreasurySettings;
import com.enterprise.openfinance.businessfinancialdata.domain.port.out.CorporateAccountReadPort;
import com.enterprise.openfinance.businessfinancialdata.domain.port.out.CorporateBalanceReadPort;
import com.enterprise.openfinance.businessfinancialdata.domain.port.out.CorporateConsentPort;
import com.enterprise.openfinance.businessfinancialdata.domain.port.out.CorporateTransactionReadPort;
import com.enterprise.openfinance.businessfinancialdata.domain.query.GetCorporateBalancesQuery;
import com.enterprise.openfinance.businessfinancialdata.domain.query.ListCorporateAccountsQuery;
import com.enterprise.openfinance.businessfinancialdata.infrastructure.config.CorporateCacheProperties;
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

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
class RedisCorporateCacheFallbackTest {

    private static final String ACCOUNTS_KEY = "openfinance:businessfinancialdata:accounts:accounts:CONS-TRSY-001:true:null";
    private static final String BALANCES_KEY = "openfinance:businessfinancialdata:balances:balances:CONS-TRSY-001:ACC-M-001";

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private CorporateConsentPort consentPort;

    @Mock
    private CorporateAccountReadPort accountReadPort;

    @Mock
    private CorporateBalanceReadPort balanceReadPort;

    @Mock
    private CorporateTransactionReadPort transactionReadPort;

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

    private CorporateTreasuryService service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-02-09T10:15:30Z"), ZoneOffset.UTC);
        RedisCorporateCacheAdapter cacheAdapter = new RedisCorporateCacheAdapter(
                redisTemplate,
                JsonMapper.builder().findAndAddModules().build(),
                new CorporateCacheProperties(),
                clock,
                registry,
                new UnservedReadMarker()
        );
        service = new CorporateTreasuryService(
                consentPort,
                accountReadPort,
                balanceReadPort,
                transactionReadPort,
                cacheAdapter,
                new CorporateTreasurySettings(Duration.ofSeconds(30), 100, 100),
                clock
        );
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(consentPort.findById("CONS-TRSY-001")).thenReturn(Optional.of(fullConsent()));
    }

    @Test
    void shouldServeCorporateAccountsFromReadModelWhenCachedEntryIsUnreadable() {
        when(valueOperations.get(ACCOUNTS_KEY)).thenReturn("{not-json");
        when(accountReadPort.findByCorporateId("CORP-001")).thenReturn(List.of(
                account("ACC-M-001", null, false),
                account("ACC-V-101", "ACC-M-001", true)
        ));

        CorporateAccountListResult result =
                service.listAccounts(new ListCorporateAccountsQuery("CONS-TRSY-001", "TPP-001", "ix-1", true, null));

        assertThat(result.cacheHit()).isFalse();
        assertThat(result.accounts()).extracting(CorporateAccountSnapshot::accountId).containsExactly("ACC-M-001", "ACC-V-101");
        InOrder inOrder = inOrder(redisTemplate, valueOperations);
        inOrder.verify(redisTemplate).delete(ACCOUNTS_KEY);
        inOrder.verify(valueOperations).set(eq(ACCOUNTS_KEY), startsWith("{"), eq(Duration.ofSeconds(30)));
    }

    /**
     * Proves that an unreadable entry on a path with no put (balances 404) is still removed, so the parse failure
     * and its warning are not repeated until the TTL expires.
     */
    @Test
    void shouldEvictUnreadableBalancesEntryAndReturnNotFoundWhenReadModelIsEmpty() {
        when(valueOperations.get(BALANCES_KEY)).thenReturn("{not-json");
        when(balanceReadPort.findByMasterAccountId("ACC-M-001")).thenReturn(List.of());

        assertThatThrownBy(() -> service.getBalances(new GetCorporateBalancesQuery("CONS-TRSY-001", "TPP-001", "ACC-M-001", "ix-2")))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(redisTemplate).delete(BALANCES_KEY);
        verify(valueOperations, never()).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void shouldServeFromReadModelWithOneRedisFailurePerMissWhenRedisIsUnavailable() {
        when(valueOperations.get(ACCOUNTS_KEY)).thenThrow(new RedisConnectionFailureException("simulated outage"));
        when(accountReadPort.findByCorporateId("CORP-001")).thenReturn(List.of(
                account("ACC-M-001", null, false),
                account("ACC-V-101", "ACC-M-001", true)
        ));

        CorporateAccountListResult result =
                service.listAccounts(new ListCorporateAccountsQuery("CONS-TRSY-001", "TPP-001", "ix-3", true, null));

        assertThat(result.cacheHit()).isFalse();
        assertThat(result.accounts()).extracting(CorporateAccountSnapshot::accountId).containsExactly("ACC-M-001", "ACC-V-101");
        verify(redisTemplate, never()).delete(anyString());
        // The write after a read Redis could not serve is skipped, so a miss pays one bounded timeout, not two.
        verify(valueOperations, never()).set(anyString(), anyString(), any(Duration.class));
        assertThat(registry.find("openfinance_cache_fallback_total").counters())
                .singleElement()
                .satisfies(counter -> assertThat(counter.getId().getTag("operation")).isEqualTo("read"));
    }

    private static CorporateConsentContext fullConsent() {
        return new CorporateConsentContext(
                "CONS-TRSY-001",
                "TPP-001",
                "CORP-001",
                "FULL",
                Set.of("READACCOUNTS", "READBALANCES", "READTRANSACTIONS"),
                Set.of("ACC-M-001", "ACC-V-101", "ACC-V-102"),
                Instant.parse("2099-01-01T00:00:00Z")
        );
    }

    private static CorporateAccountSnapshot account(String accountId, String masterAccountId, boolean virtual) {
        return new CorporateAccountSnapshot(
                accountId,
                "CORP-001",
                masterAccountId,
                "AE210001000000123456789",
                "AED",
                "Enabled",
                virtual ? "Virtual" : "Current",
                virtual
        );
    }
}
