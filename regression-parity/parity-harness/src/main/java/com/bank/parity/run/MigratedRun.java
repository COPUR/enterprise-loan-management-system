package com.bank.parity.run;

import java.util.List;
import java.util.Map;

/**
 * What a migrated-read scenario (LP-02, CR-02) compared against (design section 1.5): the legacy rows at a
 * snapshot, a deterministic sample of keys, and the declared currency, written to the report per scenario.
 *
 * @param monolithSide always {@code legacy-rows}: the rows through the reviewed projection, never "monolith behaviour"
 * @param snapshot     {@code database}, {@code pg_current_snapshot}, {@code rowCount} of the read
 * @param currency     {@code USD (declared; the monolith stores none)}
 */
public record MigratedRun(String monolithSide, Map<String, String> snapshot, Sample sample, String currency) {

    public static final String LEGACY_ROWS = "legacy-rows";

    public MigratedRun {
        snapshot = snapshot == null ? Map.of() : java.util.Collections.unmodifiableMap(new java.util.TreeMap<>(snapshot));
    }

    /** @param seed the run id; {@code selected} in projection order */
    public record Sample(String seed, int total, List<String> selected) {
        public Sample {
            selected = List.copyOf(selected);
        }
    }
}
