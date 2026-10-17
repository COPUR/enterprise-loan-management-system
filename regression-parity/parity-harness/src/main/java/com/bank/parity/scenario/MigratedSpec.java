package com.bank.parity.scenario;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A migrated-read scenario (design section 1.4, rows LP-02 and CR-02): the monolith side is the legacy rows at
 * the backfill snapshot, projected into the API's field names by SQL in the catalog, read for a sample of keys.
 *
 * @param source  {@code monolith-db} (the only source): the scenario is NOT_RUNNABLE without {@code --monolith-db}
 * @param key     the projection column and the path variable bound to it on the services side ({@code loanId})
 * @param reads   one API read per projection file, each played once per sampled key
 * @param derived path to the match-less registry rule that documents a value the monolith never stored
 * @param ignore  extra volatile paths for every expanded step
 */
public record MigratedSpec(String source, String key, Sample sample, List<Read> reads, Map<String, String> derived,
                           List<String> ignore) {

    public static final String MONOLITH_DB = "monolith-db";

    public MigratedSpec {
        sample = sample == null ? Sample.DEFAULT : sample;
        reads = reads == null ? List.of() : List.copyOf(reads);
        derived = derived == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(derived));
        ignore = ignore == null ? List.of() : List.copyOf(ignore);
    }

    /**
     * @param allUpTo every key when the projection holds at most this many rows
     * @param size    otherwise this many keys by {@code md5(seed || key)}, plus min and max when {@code minMax}
     */
    public record Sample(int allUpTo, int size, boolean minMax) {
        public static final Sample DEFAULT = new Sample(200, 20, true);
    }

    /** @param projection path of the SQL file, relative to the catalog directory */
    public record Read(String operation, String actor, String projection) {
    }
}
