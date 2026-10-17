package com.bank.parity.state;

import com.bank.parity.target.Route;
import com.bank.parity.target.RouteTable;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * {@code catalog/state.yaml} (design section 3): for each money-moving operation, the read that shows its stored
 * state and the actor that plays it. After a step whose two statuses are 2xx, the runner plays the read on each
 * side and compares it with that side's own command response on the paths both bodies share.
 */
public final class ReadBackTable {

    /**
     * @param key path-variable name to a JSON path in the command response, for reads whose id the step did not
     *            capture ({@code transactionId: $.transactionId}); a variable already captured is used as is
     */
    public record ReadBack(String read, String actor, Map<String, String> key) {
        public ReadBack {
            key = key == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(key));
        }
    }

    private static final Set<String> TOP_KEYS = Set.of("readBack");
    private static final Set<String> ENTRY_KEYS = Set.of("read", "actor", "key");

    private final Map<String, ReadBack> entries;
    /** Operations that move state (review M1); null until bound to the routes, then the entries' keys stand in. */
    private final Set<String> writes;

    private ReadBackTable(Map<String, ReadBack> entries, Set<String> writes) {
        this.entries = Collections.unmodifiableMap(new LinkedHashMap<>(entries));
        this.writes = writes == null ? null : Set.copyOf(writes);
    }

    /** A table that knows no routes: the operations with a read-back are taken to be the writes (tests). */
    public static ReadBackTable of(Map<String, ReadBack> entries) {
        return new ReadBackTable(entries, null);
    }

    /** @param writes the operations that move state, for a table that is not bound to route tables */
    public static ReadBackTable of(Map<String, ReadBack> entries, Set<String> writes) {
        return new ReadBackTable(entries, writes);
    }

    /** Strict load: unknown keys and entries without {@code read} and {@code actor} fail. */
    public static ReadBackTable load(Path yaml) {
        JsonNode root;
        try {
            root = new ObjectMapper(new YAMLFactory()).readTree(yaml.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read read-back table " + yaml, e);
        }
        List<String> problems = new ArrayList<>();
        Map<String, ReadBack> entries = new LinkedHashMap<>();
        if (root == null || !root.isObject() || root.get("readBack") == null || !root.get("readBack").isObject()) {
            problems.add("the file must be a mapping with readBack: {operation: {read, actor[, key]}}");
        } else {
            root.fieldNames().forEachRemaining(k -> {
                if (!TOP_KEYS.contains(k)) {
                    problems.add(k + " is not a known key (allowed: " + TOP_KEYS + ")");
                }
            });
            Iterator<Map.Entry<String, JsonNode>> it = root.get("readBack").fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                String at = "readBack." + e.getKey();
                JsonNode entry = e.getValue();
                if (!entry.isObject()) {
                    problems.add(at + " must be {read, actor[, key]}");
                    continue;
                }
                entry.fieldNames().forEachRemaining(k -> {
                    if (!ENTRY_KEYS.contains(k)) {
                        problems.add(at + "." + k + " is not a known key (allowed: " + ENTRY_KEYS + ")");
                    }
                });
                String read = entry.hasNonNull("read") ? entry.get("read").asText() : null;
                String actor = entry.hasNonNull("actor") ? entry.get("actor").asText() : null;
                if (read == null || actor == null) {
                    problems.add(at + " needs read and actor");
                }
                Map<String, String> key = new LinkedHashMap<>();
                if (entry.has("key")) {
                    if (!entry.get("key").isObject()) {
                        problems.add(at + ".key must map a path variable to a JSON path");
                    } else {
                        entry.get("key").fields().forEachRemaining(k -> {
                            if (!k.getValue().asText().startsWith("$")) {
                                problems.add(at + ".key." + k.getKey() + " must be a JSON path starting with $");
                            }
                            key.put(k.getKey(), k.getValue().asText());
                        });
                    }
                }
                entries.put(e.getKey(), new ReadBack(read, actor, key));
            }
        }
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException("invalid read-back table " + yaml + ":\n  " + String.join("\n  ", problems));
        }
        return new ReadBackTable(entries, null);
    }

    /**
     * The same table bound to the route tables: every read is checked ({@link #validate}) and an operation moves
     * state when its services route (or, unrouted there, its monolith route) {@link Route#writes() writes}: by HTTP
     * method unless the route marks {@code effect}. An operation neither side routes is no write (it cannot be played).
     */
    public ReadBackTable withRoutes(RouteTable monolith, RouteTable services) {
        validate(monolith, services);
        Set<String> writing = new java.util.LinkedHashSet<>();
        Set<String> operations = new java.util.LinkedHashSet<>(services.all().keySet());
        operations.addAll(monolith.all().keySet());
        for (String operation : operations) {
            Route route = services.route(operation).or(() -> monolith.route(operation)).orElseThrow();
            if (route.writes()) {
                writing.add(operation);
            }
        }
        return new ReadBackTable(entries, writing);
    }

    /** Whether {@code operation} moves stored state (so a run without its read-back has not compared that state). */
    public boolean writes(String operation) {
        return writes == null ? entries.containsKey(operation) : writes.contains(operation);
    }

    /** Every read must be an operation both route tables know, or a side could never play it. */
    public void validate(RouteTable monolith, RouteTable services) {
        List<String> problems = new ArrayList<>();
        entries.forEach((operation, rb) -> {
            if (monolith.route(rb.read()).isEmpty()) {
                problems.add(operation + ": read " + rb.read() + " has no monolith route");
            }
            if (services.route(rb.read()).isEmpty()) {
                problems.add(operation + ": read " + rb.read() + " has no services route");
            }
        });
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException("read-back table: " + String.join("; ", problems));
        }
    }

    public Optional<ReadBack> forOperation(String operation) {
        return Optional.ofNullable(entries.get(operation));
    }

    public Map<String, ReadBack> all() {
        return entries;
    }
}
