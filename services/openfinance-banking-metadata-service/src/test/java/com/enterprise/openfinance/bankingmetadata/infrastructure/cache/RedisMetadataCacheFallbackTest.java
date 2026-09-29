package com.enterprise.openfinance.bankingmetadata.infrastructure.cache;

import com.enterprise.openfinance.bankingmetadata.application.MetadataService;
import com.enterprise.openfinance.bankingmetadata.domain.exception.ResourceNotFoundException;
import com.enterprise.openfinance.bankingmetadata.domain.model.AccountSchemeMetadata;
import com.enterprise.openfinance.bankingmetadata.domain.model.MetadataConsentContext;
import com.enterprise.openfinance.bankingmetadata.domain.model.MetadataItemResult;
import com.enterprise.openfinance.bankingmetadata.domain.model.MetadataSettings;
import com.enterprise.openfinance.bankingmetadata.domain.port.out.AccountMetadataReadPort;
import com.enterprise.openfinance.bankingmetadata.domain.port.out.MetadataConsentPort;
import com.enterprise.openfinance.bankingmetadata.domain.port.out.PartyMetadataReadPort;
import com.enterprise.openfinance.bankingmetadata.domain.port.out.StandingOrderMetadataReadPort;
import com.enterprise.openfinance.bankingmetadata.domain.port.out.TransactionMetadataReadPort;
import com.enterprise.openfinance.bankingmetadata.domain.query.GetAccountMetadataQuery;
import com.enterprise.openfinance.bankingmetadata.domain.query.GetPartiesMetadataQuery;
import com.enterprise.openfinance.bankingmetadata.infrastructure.config.MetadataCacheProperties;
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
 * Lives under infrastructure/** because the test source set compiles only that package (build.gradle).
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
class RedisMetadataCacheFallbackTest {

    private static final String ACCOUNT_KEY = "openfinance:bankingmetadata:account:account:CONS-META-001:ACC-001";
    private static final String PARTIES_KEY = "openfinance:bankingmetadata:parties:parties:CONS-META-001:ACC-001";

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private MetadataConsentPort consentPort;

    @Mock
    private TransactionMetadataReadPort transactionReadPort;

    @Mock
    private PartyMetadataReadPort partyReadPort;

    @Mock
    private AccountMetadataReadPort accountReadPort;

    @Mock
    private StandingOrderMetadataReadPort standingOrderReadPort;

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

    private MetadataService service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-02-09T10:15:30Z"), ZoneOffset.UTC);
        RedisMetadataCacheAdapter cacheAdapter = new RedisMetadataCacheAdapter(
                redisTemplate,
                JsonMapper.builder().findAndAddModules().build(),
                new MetadataCacheProperties(),
                clock,
                registry
        );
        service = new MetadataService(
                consentPort,
                transactionReadPort,
                partyReadPort,
                accountReadPort,
                standingOrderReadPort,
                cacheAdapter,
                new MetadataSettings(Duration.ofSeconds(30), 20, 100),
                clock
        );
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(consentPort.findById("CONS-META-001")).thenReturn(Optional.of(consent()));
    }

    @Test
    void shouldServeAccountMetadataFromReadModelWhenCachedEntryIsUnreadable() {
        when(valueOperations.get(ACCOUNT_KEY)).thenReturn("{not-json");
        when(accountReadPort.findByAccountId("ACC-001")).thenReturn(Optional.of(new AccountSchemeMetadata("ACC-001", "IBAN", null)));

        MetadataItemResult<AccountSchemeMetadata> result =
                service.getAccountMetadata(new GetAccountMetadataQuery("CONS-META-001", "TPP-001", "ACC-001", "ix-1"));

        assertThat(result.cacheHit()).isFalse();
        assertThat(result.item().accountId()).isEqualTo("ACC-001");
        InOrder inOrder = inOrder(redisTemplate, valueOperations);
        inOrder.verify(redisTemplate).delete(ACCOUNT_KEY);
        inOrder.verify(valueOperations).set(eq(ACCOUNT_KEY), startsWith("{"), eq(Duration.ofSeconds(30)));
    }

    /**
     * Proves that an unreadable entry on a path with no put (parties 404) is still removed, so the parse failure
     * and its warning are not repeated until the TTL expires.
     */
    @Test
    void shouldEvictUnreadablePartiesEntryAndReturnNotFoundWhenReadModelIsEmpty() {
        when(valueOperations.get(PARTIES_KEY)).thenReturn("{not-json");
        when(partyReadPort.findByAccountId("ACC-001")).thenReturn(List.of());

        assertThatThrownBy(() -> service.getParties(new GetPartiesMetadataQuery("CONS-META-001", "TPP-001", "ACC-001", "ix-1")))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(redisTemplate).delete(PARTIES_KEY);
        verify(valueOperations, never()).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void shouldServeFromReadModelWithOneRedisFailurePerMissWhenRedisIsUnavailable() {
        when(valueOperations.get(ACCOUNT_KEY)).thenThrow(new RedisConnectionFailureException("simulated outage"));
        when(accountReadPort.findByAccountId("ACC-001")).thenReturn(Optional.of(new AccountSchemeMetadata("ACC-001", "IBAN", null)));

        MetadataItemResult<AccountSchemeMetadata> result =
                service.getAccountMetadata(new GetAccountMetadataQuery("CONS-META-001", "TPP-001", "ACC-001", "ix-3"));

        assertThat(result.cacheHit()).isFalse();
        assertThat(result.item().schemeName()).isEqualTo("IBAN");
        verify(redisTemplate, never()).delete(anyString());
        // The write after a read Redis could not serve is skipped, so a miss pays one bounded timeout, not two.
        verify(valueOperations, never()).set(anyString(), anyString(), any(Duration.class));
        assertThat(registry.find("openfinance_cache_fallback_total").counters())
                .singleElement()
                .satisfies(counter -> assertThat(counter.getId().getTag("operation")).isEqualTo("read"));
    }

    private static MetadataConsentContext consent() {
        return new MetadataConsentContext(
                "CONS-META-001",
                "TPP-001",
                Set.of("READTRANSACTIONS", "READPARTIES", "READMETADATA", "READSTANDINGORDERS"),
                Set.of("ACC-001", "ACC-002"),
                Instant.parse("2099-01-01T00:00:00Z")
        );
    }
}
