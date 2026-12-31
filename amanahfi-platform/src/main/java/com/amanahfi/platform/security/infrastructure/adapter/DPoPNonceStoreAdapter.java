package com.amanahfi.platform.security.infrastructure.adapter;

import com.amanahfi.platform.security.port.out.DPoPNonceStore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * DPoP nonce store adapter implementation with Redis support and bounded per-user nonce revocation.
 * Falls back to in-memory storage when Redis is unavailable.
 */
@Component
@Slf4j
public class DPoPNonceStoreAdapter implements DPoPNonceStore {

    private final Optional<RedisTemplate<String, Object>> redisTemplate;

    @Value("${amanahfi.security.dpop.redis.enabled:true}")
    private boolean redisEnabled;

    @Value("${amanahfi.security.dpop.nonce.validity.minutes:10}")
    private long nonceValidityMinutes = 10L;

    @Value("${amanahfi.security.dpop.token.validity.hours:24}")
    private long tokenValidityHours = 24L;

    @Value("${amanahfi.security.dpop.cleanup.interval.minutes:5}")
    private long cleanupIntervalMinutes = 5L;

    private final SecureRandom secureRandom = new SecureRandom();
    private final ConcurrentHashMap<String, NonceEntry> nonces = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Set<String>> userNonces = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, TokenEntry> tokenIds = new ConcurrentHashMap<>();
    private final ScheduledExecutorService cleanupScheduler;

    private final AtomicLong totalNonces = new AtomicLong(0);
    private final AtomicLong usedNonces = new AtomicLong(0);
    private final AtomicLong replayAttempts = new AtomicLong(0);

    private static final String NONCE_KEY_PREFIX = "dpop:nonce:";
    private static final String USER_NONCES_KEY_PREFIX = "dpop:user:nonces:";
    private static final String TOKEN_KEY_PREFIX = "dpop:token:";
    private static final String STATS_KEY_PREFIX = "dpop:stats:";

    public DPoPNonceStoreAdapter(
            Optional<RedisTemplate<String, Object>> redisTemplate,
            @Qualifier("scheduledVirtualThreadExecutor") ScheduledExecutorService scheduledExecutor
    ) {
        this.redisTemplate = redisTemplate;
        this.cleanupScheduler = scheduledExecutor;

        if (!isRedisAvailable()) {
            cleanupScheduler.scheduleAtFixedRate(
                    this::cleanupExpired,
                    cleanupIntervalMinutes,
                    cleanupIntervalMinutes,
                    TimeUnit.MINUTES
            );
            log.info("DPoP nonce store initialized with in-memory storage and cleanup interval: {} minutes",
                    cleanupIntervalMinutes);
        } else {
            log.info("DPoP nonce store initialized with Redis backend");
        }
    }

    @Override
    public String generateNonce() {
        return createNonce(null);
    }

    @Override
    public String generateNonceForUser(String userId) {
        String normUser = normalizeRequiredUserId(userId);
        return createNonce(normUser);
    }

    @Override
    public void associateNonceWithUser(String nonce, String userId) {
        if (nonce == null || nonce.isBlank()) {
            throw new IllegalArgumentException("nonce must be non-blank");
        }
        String normUser = normalizeRequiredUserId(userId);
        if (isRedisAvailable()) {
            associateNonceInRedis(nonce, normUser);
            return;
        }
        nonces.computeIfPresent(nonce, (k, existing) -> {
            if (existing.isExpired() || existing.isUsed()) {
                return existing;
            }
            removeUserIndexMapping(existing.userId(), nonce);
            userNonces.computeIfAbsent(normUser, ignored -> ConcurrentHashMap.newKeySet()).add(nonce);
            return existing.withUserId(normUser);
        });
    }

    @Override
    public boolean isValidNonce(String nonce) {
        if (nonce == null || nonce.trim().isEmpty()) {
            log.debug("Invalid nonce: null or empty");
            return false;
        }
        if (isRedisAvailable()) {
            return isValidNonceInRedis(nonce);
        }
        NonceEntry entry = nonces.get(nonce);
        if (entry == null) {
            log.debug("Nonce not found");
            return false;
        }
        if (entry.isUsed()) {
            log.warn("Nonce already used (replay attempt)");
            replayAttempts.incrementAndGet();
            return false;
        }
        if (entry.isExpired()) {
            log.debug("Nonce expired");
            return false;
        }
        return true;
    }

    @Override
    public void markNonceAsUsed(String nonce) {
        if (nonce == null || nonce.isBlank()) {
            return;
        }
        if (isRedisAvailable()) {
            useNonceInRedis(nonce);
            return;
        }
        NonceEntry entry = nonces.get(nonce);
        if (entry != null) {
            nonces.put(nonce, entry.markAsUsed());
            removeUserIndexMapping(entry.userId(), nonce);
            usedNonces.incrementAndGet();
        } else {
            log.warn("Attempted to mark non-existent nonce as used");
        }
    }

    @Override
    public boolean isTokenIdUsed(String tokenId) {
        if (tokenId == null || tokenId.trim().isEmpty()) {
            log.debug("Invalid token ID: null or empty");
            return false;
        }
        if (isRedisAvailable() && hasTokenInRedis(tokenId)) {
            replayAttempts.incrementAndGet();
            return true;
        }
        TokenEntry entry = tokenIds.get(tokenId);
        if (entry == null) {
            return false;
        }
        if (entry.isExpired()) {
            tokenIds.remove(tokenId);
            return false;
        }
        log.warn("Token ID already used (replay attempt)");
        replayAttempts.incrementAndGet();
        return true;
    }

    @Override
    public void storeTokenId(String tokenId, Instant expiresAt) {
        if (tokenId == null || tokenId.trim().isEmpty()) {
            log.warn("Cannot store invalid token ID: null or empty");
            return;
        }
        if (isRedisAvailable()) {
            storeTokenInRedis(tokenId, tokenId);
            return;
        }
        Instant expiration = expiresAt != null
                ? expiresAt
                : Instant.now().plusSeconds(tokenValidityHours * 3600);
        tokenIds.put(tokenId, new TokenEntry(tokenId, expiration));
    }

    @Override
    public void cleanupExpired() {
        int expiredNonces = 0;
        for (String nonceKey : nonces.keySet()) {
            NonceEntry entry = nonces.get(nonceKey);
            if (entry != null && entry.isExpired() && nonces.remove(nonceKey, entry)) {
                removeUserIndexMapping(entry.userId(), nonceKey);
                expiredNonces++;
            }
        }

        int expiredTokens = 0;
        for (String tokenKey : tokenIds.keySet()) {
            TokenEntry entry = tokenIds.get(tokenKey);
            if (entry != null && entry.isExpired() && tokenIds.remove(tokenKey, entry)) {
                expiredTokens++;
            }
        }

        if (expiredNonces > 0 || expiredTokens > 0) {
            log.info("Cleaned up {} expired nonces and {} expired token IDs",
                    expiredNonces, expiredTokens);
        }
    }

    @Override
    public void invalidateNoncesForUser(String userId) {
        if (userId == null || userId.trim().isEmpty()) {
            log.warn("Cannot invalidate nonces for invalid user ID: null or empty");
            return;
        }
        String normUser = userId.trim();
        if (isRedisAvailable()) {
            invalidateUserNoncesInRedis(normUser);
            return;
        }
        Set<String> mapped = userNonces.remove(normUser);
        if (mapped != null) {
            for (String nonce : mapped) {
                nonces.remove(nonce);
            }
            log.info("Invalidated {} nonces for user {}", mapped.size(), normUser);
        }
    }

    @Override
    public NonceStatistics getStatistics() {
        long activeNonces = nonces.values().stream()
                .mapToLong(entry -> entry.isExpired() || entry.isUsed() ? 0 : 1)
                .sum();
        long expiredNonces = nonces.values().stream()
                .mapToLong(entry -> entry.isExpired() ? 1 : 0)
                .sum();
        return new NonceStatistics(
                totalNonces.get(),
                activeNonces,
                usedNonces.get(),
                expiredNonces,
                replayAttempts.get()
        );
    }

    private String createNonce(String userId) {
        byte[] nonceBytes = new byte[32];
        secureRandom.nextBytes(nonceBytes);
        String nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(nonceBytes);

        if (isRedisAvailable()) {
            storeNonceInRedis(nonce, userId);
        } else {
            Instant expiresAt = Instant.now().plusSeconds(nonceValidityMinutes * 60);
            nonces.put(nonce, new NonceEntry(nonce, expiresAt, false, userId));
            if (userId != null) {
                userNonces.computeIfAbsent(userId, ignored -> ConcurrentHashMap.newKeySet()).add(nonce);
            }
        }

        totalNonces.incrementAndGet();
        incrementStat("total_nonces");
        return nonce;
    }

    private void removeUserIndexMapping(String userId, String nonce) {
        if (userId == null || nonce == null) {
            return;
        }
        userNonces.computeIfPresent(userId, (ignored, set) -> {
            set.remove(nonce);
            return set.isEmpty() ? null : set;
        });
    }

    private static String normalizeRequiredUserId(String userId) {
        if (userId == null || userId.trim().isEmpty()) {
            throw new IllegalArgumentException("userId must be non-blank");
        }
        return userId.trim();
    }

    private record NonceEntry(
            String nonce,
            Instant expiresAt,
            boolean used,
            String userId
    ) {
        boolean isExpired() {
            return Instant.now().isAfter(expiresAt);
        }

        boolean isUsed() {
            return used;
        }

        NonceEntry markAsUsed() {
            return new NonceEntry(nonce, expiresAt, true, userId);
        }

        NonceEntry withUserId(String assignedUserId) {
            return new NonceEntry(nonce, expiresAt, used, assignedUserId);
        }
    }

    private record TokenEntry(
            String tokenId,
            Instant expiresAt
    ) {
        boolean isExpired() {
            return Instant.now().isAfter(expiresAt);
        }
    }

    private boolean isRedisAvailable() {
        return redisEnabled && redisTemplate.isPresent();
    }

    private void storeNonceInRedis(String nonce, String userId) {
        String key = NONCE_KEY_PREFIX + nonce;
        RedisTemplate<String, Object> redis = redisTemplate.get();
        Duration ttl = Duration.ofMinutes(nonceValidityMinutes);
        try {
            redis.opsForValue().set(key, "unused", ttl);
        } catch (Exception e) {
            log.error("Failed to store nonce in Redis, falling back to in-memory: {}", e.getMessage());
            Instant expiresAt = Instant.now().plusSeconds(nonceValidityMinutes * 60);
            nonces.put(nonce, new NonceEntry(nonce, expiresAt, false, userId));
            if (userId != null) {
                userNonces.computeIfAbsent(userId, ignored -> ConcurrentHashMap.newKeySet()).add(nonce);
            }
            return;
        }
        if (userId != null) {
            try {
                String userKey = USER_NONCES_KEY_PREFIX + userId;
                redis.opsForSet().add(userKey, nonce);
                redis.expire(userKey, ttl);
            } catch (Exception indexEx) {
                try {
                    redis.delete(key);
                } catch (Exception cleanupEx) {
                    log.error("Failed to roll back unindexed Redis DPoP nonce: {}", cleanupEx.getMessage());
                }
                throw new IllegalStateException("Failed to index user DPoP nonce in Redis", indexEx);
            }
        }
    }

    private void associateNonceInRedis(String nonce, String userId) {
        try {
            RedisTemplate<String, Object> redis = redisTemplate.get();
            Object current = redis.opsForValue().get(NONCE_KEY_PREFIX + nonce);
            if ("unused".equals(current)) {
                String userKey = USER_NONCES_KEY_PREFIX + userId;
                redis.opsForSet().add(userKey, nonce);
                redis.expire(userKey, Duration.ofMinutes(nonceValidityMinutes));
            }
        } catch (Exception e) {
            log.error("Failed to associate nonce with user in Redis: {}", e.getMessage());
        }
    }

    private void invalidateUserNoncesInRedis(String userId) {
        try {
            RedisTemplate<String, Object> redis = redisTemplate.get();
            String userKey = USER_NONCES_KEY_PREFIX + userId;
            Set<Object> members = redis.opsForSet().members(userKey);
            if (members != null && !members.isEmpty()) {
                List<String> keys = members.stream()
                        .map(m -> NONCE_KEY_PREFIX + String.valueOf(m))
                        .toList();
                redis.delete(keys);
            }
            redis.delete(userKey);
        } catch (Exception e) {
            log.error("Failed to invalidate user nonces in Redis: {}", e.getMessage());
        }
    }

    private boolean isValidNonceInRedis(String nonce) {
        try {
            String key = NONCE_KEY_PREFIX + nonce;
            RedisTemplate<String, Object> redis = redisTemplate.get();
            String value = (String) redis.opsForValue().get(key);
            if ("used".equals(value)) {
                incrementStat("replay_attempts");
                return false;
            }
            return "unused".equals(value);
        } catch (Exception e) {
            log.error("Failed to validate nonce in Redis: {}", e.getMessage());
            return false;
        }
    }

    private boolean useNonceInRedis(String nonce) {
        try {
            String key = NONCE_KEY_PREFIX + nonce;
            RedisTemplate<String, Object> redis = redisTemplate.get();
            String currentValue = (String) redis.opsForValue().get(key);
            if (currentValue == null || "used".equals(currentValue)) {
                incrementStat("replay_attempts");
                return false;
            }
            redis.opsForValue().set(key, "used", Duration.ofMinutes(nonceValidityMinutes));
            incrementStat("used_nonces");
            return true;
        } catch (Exception e) {
            log.error("Failed to use nonce in Redis: {}", e.getMessage());
            return false;
        }
    }

    private void storeTokenInRedis(String tokenId, String associatedData) {
        try {
            String key = TOKEN_KEY_PREFIX + tokenId;
            RedisTemplate<String, Object> redis = redisTemplate.get();
            redis.opsForValue().set(key, associatedData, Duration.ofHours(tokenValidityHours));
        } catch (Exception e) {
            log.error("Failed to store token in Redis, falling back to in-memory: {}", e.getMessage());
            TokenEntry entry = new TokenEntry(tokenId, Instant.now().plusSeconds(tokenValidityHours * 3600));
            tokenIds.put(tokenId, entry);
        }
    }

    private boolean hasTokenInRedis(String tokenId) {
        try {
            String key = TOKEN_KEY_PREFIX + tokenId;
            RedisTemplate<String, Object> redis = redisTemplate.get();
            return Boolean.TRUE.equals(redis.hasKey(key));
        } catch (Exception e) {
            log.error("Failed to check token in Redis: {}", e.getMessage());
            return false;
        }
    }

    private void incrementStat(String statName) {
        if (isRedisAvailable()) {
            try {
                String key = STATS_KEY_PREFIX + statName;
                RedisTemplate<String, Object> redis = redisTemplate.get();
                redis.opsForValue().increment(key);
            } catch (Exception e) {
                log.error("Failed to increment stat in Redis: {}", e.getMessage());
            }
        }
    }
}
