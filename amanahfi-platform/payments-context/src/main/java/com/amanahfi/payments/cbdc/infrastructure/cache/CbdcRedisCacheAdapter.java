package com.amanahfi.payments.cbdc.infrastructure.cache;

import com.amanahfi.payments.cbdc.domain.CbdcTransfer;
import com.amanahfi.payments.cbdc.domain.CbdcTransferStatus;
import com.amanahfi.payments.cbdc.domain.CbdcWallet;
import com.amanahfi.payments.cbdc.domain.CbdcWalletStatus;
import com.amanahfi.payments.cbdc.port.out.CbdcCachePort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

@Component
public class CbdcRedisCacheAdapter implements CbdcCachePort {

    private static final String WALLET_KEY_PREFIX = "cbdc:mvp:wallet:";
    private static final String TRANSFER_KEY_PREFIX = "cbdc:mvp:transfer:";
    private static final Duration CACHE_TTL = Duration.ofHours(24);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public CbdcRedisCacheAdapter(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    public void putWallet(CbdcWallet wallet) {
        CachedWallet payload = new CachedWallet(
            wallet.getWalletId(),
            wallet.getOwnerId(),
            wallet.getLfiId(),
            wallet.getCurrency(),
            wallet.getBalanceMinor().longValueExact(),
            wallet.getStatus().name(),
            wallet.getFreezeReason(),
            wallet.getCreatedAt(),
            wallet.getUpdatedAt(),
            wallet.getVersion()
        );
        redisTemplate.opsForValue().set(
            WALLET_KEY_PREFIX + wallet.getWalletId(),
            objectMapper.writeValueAsString(payload),
            CACHE_TTL
        );
    }

    @Override
    public Optional<CbdcWallet> getWallet(String walletId) {
        String raw = redisTemplate.opsForValue().get(WALLET_KEY_PREFIX + walletId);
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        CachedWallet cached = objectMapper.readValue(raw, CachedWallet.class);
        return Optional.of(CbdcWallet.reconstitute(
            cached.walletId(),
            cached.ownerId(),
            cached.lfiId(),
            cached.currency(),
            BigInteger.valueOf(cached.balanceMinor()),
            CbdcWalletStatus.valueOf(cached.status()),
            cached.freezeReason(),
            cached.createdAt(),
            cached.updatedAt(),
            cached.version()
        ));
    }

    @Override
    public void putTransfer(CbdcTransfer transfer) {
        CachedTransfer payload = new CachedTransfer(
            transfer.transferId(),
            transfer.idempotencyKey(),
            transfer.fromWalletId(),
            transfer.toWalletId(),
            transfer.amountMinor().longValueExact(),
            transfer.currency(),
            transfer.status().name(),
            transfer.createdAt()
        );
        redisTemplate.opsForValue().set(
            TRANSFER_KEY_PREFIX + transfer.idempotencyKey(),
            objectMapper.writeValueAsString(payload),
            CACHE_TTL
        );
    }

    @Override
    public Optional<CbdcTransfer> getTransferByIdempotencyKey(String idempotencyKey) {
        String raw = redisTemplate.opsForValue().get(TRANSFER_KEY_PREFIX + idempotencyKey);
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        CachedTransfer cached = objectMapper.readValue(raw, CachedTransfer.class);
        return Optional.of(new CbdcTransfer(
            cached.transferId(),
            cached.idempotencyKey(),
            cached.fromWalletId(),
            cached.toWalletId(),
            BigInteger.valueOf(cached.amountMinor()),
            cached.currency(),
            CbdcTransferStatus.valueOf(cached.status()),
            cached.createdAt()
        ));
    }

    private record CachedWallet(
        String walletId,
        String ownerId,
        String lfiId,
        String currency,
        long balanceMinor,
        String status,
        String freezeReason,
        Instant createdAt,
        Instant updatedAt,
        Long version
    ) {
    }

    private record CachedTransfer(
        String transferId,
        String idempotencyKey,
        String fromWalletId,
        String toWalletId,
        long amountMinor,
        String currency,
        String status,
        Instant createdAt
    ) {
    }
}
