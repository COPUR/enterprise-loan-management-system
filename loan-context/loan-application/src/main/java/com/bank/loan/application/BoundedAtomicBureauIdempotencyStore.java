package com.bank.loan.application;

import com.bank.loan.application.dto.BureauScoreResponse;

import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * Bounded, atomic in-memory fallback for {@link BureauScoringIdempotencyStore} when no JPA store is wired.
 */
public class BoundedAtomicBureauIdempotencyStore implements BureauScoringIdempotencyStore {

    public static final int DEFAULT_MAX_ENTRIES = 10_000;
    private static final Duration DEFAULT_TTL = Duration.ofHours(24);

    private final int maxEntries;
    private final Duration ttl;
    private final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();
    private final ConcurrentLinkedDeque<String> insertionOrder = new ConcurrentLinkedDeque<>();

    public BoundedAtomicBureauIdempotencyStore() {
        this(DEFAULT_MAX_ENTRIES, DEFAULT_TTL);
    }

    public BoundedAtomicBureauIdempotencyStore(int maxEntries, Duration ttl) {
        if (maxEntries <= 0) {
            throw new IllegalArgumentException("maxEntries must be positive");
        }
        this.maxEntries = maxEntries;
        this.ttl = ttl != null ? ttl : DEFAULT_TTL;
    }

    @Override
    public Reservation acquire(String scopedKey, String fingerprint) {
        Instant now = Instant.now();
        evictExpiredOrOverflow(now);

        final Reservation[] result = new Reservation[1];
        entries.compute(scopedKey, (key, existing) -> {
            if (existing == null || existing.expiresAt().isBefore(now)) {
                insertionOrder.addLast(key);
                result[0] = Reservation.acquired();
                return new Entry(fingerprint, true, null, now.plus(ttl));
            }
            if (!existing.fingerprint().equals(fingerprint)) {
                throw new IllegalStateException(
                    "Idempotency-Key already bound to a different bureau scoring request");
            }
            if (existing.inProgress()) {
                throw new IllegalStateException(
                    "Bureau credit scoring already in progress for Idempotency-Key");
            }
            result[0] = Reservation.replayOf(existing.response());
            return existing;
        });
        evictExpiredOrOverflow(now);
        return result[0];
    }

    @Override
    public void complete(String scopedKey, String fingerprint, BureauScoreResponse response) {
        Instant now = Instant.now();
        entries.computeIfPresent(scopedKey, (key, existing) ->
            existing.fingerprint().equals(fingerprint)
                ? new Entry(fingerprint, false, response, now.plus(ttl))
                : existing
        );
    }

    @Override
    public void release(String scopedKey, String fingerprint) {
        entries.computeIfPresent(scopedKey, (key, existing) ->
            existing.inProgress() && existing.fingerprint().equals(fingerprint) ? null : existing
        );
    }

    @Override
    public void releaseRolledBack(String scopedKey, String fingerprint) {
        entries.computeIfPresent(scopedKey, (key, existing) ->
            existing.fingerprint().equals(fingerprint) ? null : existing
        );
    }

    public Set<String> recordedScopedKeys() {
        return Set.copyOf(entries.keySet());
    }

    public String recordedFingerprintFor(String scopedKey) {
        Entry entry = entries.get(scopedKey);
        return entry != null ? entry.fingerprint() : null;
    }

    private void evictExpiredOrOverflow(Instant now) {
        Iterator<Map.Entry<String, Entry>> it = entries.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Entry> entry = it.next();
            if (!entry.getValue().inProgress() && entry.getValue().expiresAt().isBefore(now)) {
                entries.remove(entry.getKey(), entry.getValue());
            }
        }
        while (entries.size() >= maxEntries) {
            String oldest = insertionOrder.pollFirst();
            if (oldest == null) {
                break;
            }
            Entry candidate = entries.get(oldest);
            if (candidate != null && !candidate.inProgress()) {
                entries.remove(oldest, candidate);
            }
        }
    }

    private record Entry(String fingerprint, boolean inProgress, BureauScoreResponse response, Instant expiresAt) {}
}
