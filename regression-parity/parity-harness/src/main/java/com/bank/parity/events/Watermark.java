package com.bank.parity.events;

import java.util.Map;
import java.util.TreeMap;

/**
 * Where a side's recording stood before a step: one position per store (the oracle's recorder sequence, or
 * {@code max(created_seq)} per service outbox). Opaque to the runner; the source that issued it reads from it.
 */
public record Watermark(Map<String, Long> positions) {

    public Watermark {
        positions = java.util.Collections.unmodifiableMap(new TreeMap<>(positions));
    }

    public long position(String store) {
        return positions.getOrDefault(store, 0L);
    }
}
