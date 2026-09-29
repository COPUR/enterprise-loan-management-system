package com.enterprise.openfinance.paymentinitiation.infrastructure.cache;

import com.enterprise.openfinance.paymentinitiation.domain.exception.IdempotencyConflictException;
import com.enterprise.openfinance.paymentinitiation.domain.model.IdempotencyRecord;
import com.enterprise.openfinance.paymentinitiation.domain.model.IdempotencyScope;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentIdempotencyPort;
import com.enterprise.openfinance.paymentinitiation.infrastructure.config.PaymentInitiationIdempotencyProperties;
import com.enterprise.openfinance.paymentinitiation.infrastructure.config.ConditionalOnPersistenceMode;
import com.enterprise.openfinance.paymentinitiation.infrastructure.config.PersistenceMode;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Component
@ConditionalOnPersistenceMode(PersistenceMode.MEMORY)
public class InMemoryPaymentIdempotencyAdapter implements PaymentIdempotencyPort {

    private final Map<String, IdempotencyRecord> data = new ConcurrentHashMap<>();
    private final int maxEntries;

    public InMemoryPaymentIdempotencyAdapter(PaymentInitiationIdempotencyProperties properties) {
        this.maxEntries = properties.getMaxEntries();
    }

    /** Same semantics as the durable store: expiry is a retention floor and never hides a binding. */
    @Override
    public Optional<IdempotencyRecord> find(String idempotencyKey, String tppId, Instant now) {
        return Optional.ofNullable(data.get(key(idempotencyKey, tppId)));
    }

    @Override
    public void save(IdempotencyRecord record) {
        String key = key(record.idempotencyKey(), record.tppId());
        if (!data.containsKey(key) && data.size() >= maxEntries) {
            evictOne();
        }
        if (data.putIfAbsent(key, record) != null) {
            throw new IdempotencyConflictException();
        }
    }

    private void evictOne() {
        String candidate = data.keySet().stream().findFirst().orElse(null);
        if (candidate != null) {
            data.remove(candidate);
        }
    }

    private static String key(String idempotencyKey, String tppId) {
        return new IdempotencyScope(tppId, idempotencyKey).canonicalKey();
    }
}
