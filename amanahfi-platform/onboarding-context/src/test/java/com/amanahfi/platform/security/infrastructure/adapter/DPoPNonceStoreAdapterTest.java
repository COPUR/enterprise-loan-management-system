package com.amanahfi.platform.security.infrastructure.adapter;

import com.amanahfi.platform.security.application.DPoPValidationService;
import com.amanahfi.platform.security.port.out.DPoPNonceStore;
import com.amanahfi.platform.security.port.out.JWKValidationClient;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
class DPoPNonceStoreAdapterTest {

    @Test
    void shouldTrackUseExpireCleanupAndRevokeOnlyTargetUserNoncesInMemory() throws Exception {
        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
        try {
            DPoPNonceStoreAdapter store = new DPoPNonceStoreAdapter(Optional.empty(), executor);

            String aliceN1 = store.generateNonceForUser("user-alice");
            String aliceN2 = store.generateNonce();
            store.associateNonceWithUser(aliceN2, "user-alice");
            String bobN1 = store.generateNonceForUser("user-bob");
            String bobUsed = store.generateNonceForUser("user-bob");

            assertThat(store.isValidNonce(null)).isFalse();
            assertThat(store.isValidNonce("missing")).isFalse();
            assertThat(store.isValidNonce(aliceN1)).isTrue();
            assertThat(store.isValidNonce(aliceN2)).isTrue();
            assertThat(store.isValidNonce(bobN1)).isTrue();

            store.markNonceAsUsed(bobUsed);
            assertThat(store.isValidNonce(bobUsed)).isFalse();
            store.markNonceAsUsed("non-existent");

            store.invalidateNoncesForUser("user-alice");
            store.invalidateNoncesForUser("   ");

            assertThat(store.isValidNonce(aliceN1)).isFalse();
            assertThat(store.isValidNonce(aliceN2)).isFalse();
            assertThat(store.isValidNonce(bobN1)).isTrue();

            // Token ID lifecycle + expiry cleanup
            assertThat(store.isTokenIdUsed(" ")).isFalse();
            assertThat(store.isTokenIdUsed("jti-active")).isFalse();
            store.storeTokenId(" ", Instant.now().plusSeconds(60));
            store.storeTokenId("jti-active", Instant.now().plusSeconds(60));
            assertThat(store.isTokenIdUsed("jti-active")).isTrue();
            store.storeTokenId("jti-expired", Instant.now().minusSeconds(60));
            assertThat(store.isTokenIdUsed("jti-expired")).isFalse();

            // Expire nonce cleanly and verify cleanupExpired()
            setField(store, "nonceValidityMinutes", -1L);
            String expiredNonce = store.generateNonceForUser("user-carol");
            assertThat(store.isValidNonce(expiredNonce)).isFalse();
            store.storeTokenId("jti-cleanup", Instant.now().minusSeconds(30));
            store.cleanupExpired();

            DPoPNonceStore.NonceStatistics stats = store.getStatistics();
            assertThat(stats.totalNonces()).isGreaterThanOrEqualTo(5L);
            assertThat(stats.usedNonces()).isGreaterThanOrEqualTo(1L);
            assertThat(stats.replayAttempts()).isGreaterThanOrEqualTo(2L);

            assertThatThrownBy(() -> store.generateNonceForUser(" "))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> store.associateNonceWithUser(" ", "user-alice"))
                    .isInstanceOf(IllegalArgumentException.class);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldRevokeUserNoncesInRedisSetIndexWithoutKeysScanAndCheckRedisTokenReplay() throws Exception {
        RedisTemplate<String, Object> redis = mock(RedisTemplate.class);
        ValueOperations<String, Object> valueOps = mock(ValueOperations.class);
        SetOperations<String, Object> setOps = mock(SetOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(redis.opsForSet()).thenReturn(setOps);
        when(setOps.members("dpop:user:nonces:user-alice")).thenReturn(Set.of("n-1", "n-2"));
        when(redis.hasKey("dpop:token:jti-99")).thenReturn(true);
        when(valueOps.get("dpop:nonce:assoc-1")).thenReturn("unused");
        when(valueOps.get("dpop:nonce:used-1")).thenReturn("used");
        when(valueOps.get("dpop:nonce:missing")).thenReturn(null);

        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
        try {
            DPoPNonceStoreAdapter store = new DPoPNonceStoreAdapter(Optional.of(redis), executor);
            setField(store, "redisEnabled", true);
            setField(store, "nonceValidityMinutes", 10L);
            setField(store, "tokenValidityHours", 24L);

            String nRedis = store.generateNonceForUser("user-alice");
            assertThat(nRedis).isNotBlank();
            store.associateNonceWithUser("assoc-1", "user-alice");

            assertThat(store.isValidNonce("assoc-1")).isTrue();
            assertThat(store.isValidNonce("used-1")).isFalse();
            assertThat(store.isValidNonce("missing")).isFalse();
            store.markNonceAsUsed("assoc-1");
            store.markNonceAsUsed("used-1");

            store.invalidateNoncesForUser("user-alice");

            verify(redis, never()).keys(any());
            verify(redis).delete(anyCollection());
            verify(redis).delete("dpop:user:nonces:user-alice");
            assertThat(store.isTokenIdUsed("jti-99")).isTrue();
            store.storeTokenId("jti-100", Instant.now().plusSeconds(60));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldCleanUpRedisNonceAndFailClosedWhenUserIndexWriteFails() throws Exception {
        RedisTemplate<String, Object> redis = mock(RedisTemplate.class);
        ValueOperations<String, Object> valueOps = mock(ValueOperations.class);
        SetOperations<String, Object> setOps = mock(SetOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(redis.opsForSet()).thenReturn(setOps);
        when(setOps.add(any(), any())).thenThrow(new RuntimeException("redis set write error"));

        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
        try {
            DPoPNonceStoreAdapter store = new DPoPNonceStoreAdapter(Optional.of(redis), executor);
            setField(store, "redisEnabled", true);
            setField(store, "nonceValidityMinutes", 10L);

            assertThatThrownBy(() -> store.generateNonceForUser("user-alice"))
                    .isInstanceOf(IllegalStateException.class);
            verify(redis).delete(argThat((String k) -> k.startsWith("dpop:nonce:")));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void shouldBindNoncesIssuedThroughDPoPValidationServiceToAuthenticatedUserAndRevoke() {
        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
        try {
            DPoPNonceStoreAdapter store = new DPoPNonceStoreAdapter(Optional.empty(), executor);
            DPoPValidationService service = new DPoPValidationService(mock(JWKValidationClient.class), store);

            SecurityContextHolder.clearContext();
            assertThatThrownBy(service::generateDPoPNonce)
                    .isInstanceOf(DPoPValidationService.DPoPValidationException.class);

            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken("user-alice", "n/a", List.of()));
            String aliceChallengeNonce = service.generateDPoPNonce();
            assertThat(store.isValidNonce(aliceChallengeNonce)).isTrue();

            store.invalidateNoncesForUser("user-alice");
            assertThat(store.isValidNonce(aliceChallengeNonce)).isFalse();
        } finally {
            SecurityContextHolder.clearContext();
            executor.shutdownNow();
        }
    }

    private static void setField(Object target, String name, Object val) throws Exception {
        var f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, val);
    }
}
