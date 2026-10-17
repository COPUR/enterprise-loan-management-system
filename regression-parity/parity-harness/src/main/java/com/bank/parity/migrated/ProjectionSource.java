package com.bank.parity.migrated;

import com.fasterxml.jackson.databind.JsonNode;

import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Runs a catalog projection (section 1.4 contract: one row per record, columns {@code key text, body jsonb},
 * one {@code ?} parameter, the currency) against the monolith-shaped snapshot. The JDBC adapter reads it
 * read-only at REPEATABLE READ; tests supply rows directly.
 */
public interface ProjectionSource {

    /**
     * @param rows     body per key, in projection order
     * @param snapshot what the report records: {@code database}, {@code pg_current_snapshot}, {@code rowCount}
     */
    record Projection(Map<String, JsonNode> rows, Map<String, String> snapshot) {
        public Projection {
            rows = Collections.unmodifiableMap(new LinkedHashMap<>(rows));
            snapshot = Collections.unmodifiableMap(new TreeMap<>(snapshot));
        }
    }

    Projection project(Path sql, String currency);

    /**
     * Every projection of one scenario, ideally inside one snapshot so all reads see the same rows. The default
     * runs them one by one; the JDBC source overrides it with one REPEATABLE READ transaction.
     */
    default Map<Path, Projection> projectAll(List<Path> sqls, String currency) {
        Map<Path, Projection> out = new LinkedHashMap<>();
        for (Path sql : sqls) {
            out.put(sql, project(sql, currency));
        }
        return out;
    }
}
