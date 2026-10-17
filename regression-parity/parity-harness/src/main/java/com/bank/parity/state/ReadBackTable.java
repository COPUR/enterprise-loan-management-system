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

    /** The two sides a read-back can be played on. */
    public static final String MONOLITH = "monolith";
    public static final String SERVICES = "services";
    private static final Set<String> SIDES = Set.of(MONOLITH, SERVICES);

    /**
     * {@code actor: ${step.actor}}: the read is played as whoever played the write. Open finance writes come
     * from TPP actors whose identity differs by step, and the service refuses another TPP's read, so a fixed
     * reader could not express them; a write whose reader must differ from its writer (the PSU authorises, the
     * TPP reads) names that reader on the step ({@code readBackActor}).
     */
    public static final String STEP_ACTOR = "${step.actor}";

    /**
     * @param actor  a catalog actor, or {@link #STEP_ACTOR}
     * @param key    path-variable name to a JSON path in the command response, for reads whose id the step did not
     *               capture ({@code transactionId: $.transactionId}); a variable already captured is used as is
     * @param sides  the sides the read is played on ({@code monolith}, {@code services}); both unless the entry says
     *               otherwise, e.g. a read only the service has (the ledger's journal entry: the monolith has no journal).
     *               A side not named is never read for this operation, and the facet's basis says so. The services
     *               side, the one under test, can never be left out: a read-back that skipped it would hide the
     *               stored state the facet claims to have compared (review round 12, m1)
     * @param ignore JSON paths left out of the read-back comparison on both sides (never of the step's own
     *               comparison): what the answer carries but the store does not, such as a fact about the call
     *               rather than the stored resource (the journal's {@code replay}, {@code $.Meta.IdempotencyReplay})
     * @param sideIgnore paths left out on one side only, by side: what that side's answer carries but its store does
     *               not (the monolith echoes a collection amount as sent where its store keeps the currency scale);
     *               the other side's stored value is still compared with its own answer (review round 12, M4)
     */
    public record ReadBack(String read, String actor, Map<String, String> key, Set<String> sides, List<String> ignore,
                           Map<String, List<String>> sideIgnore) {
        public ReadBack {
            key = key == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(key));
            sides = sides == null || sides.isEmpty() ? SIDES : Set.copyOf(sides);
            if (!SIDES.containsAll(sides)) {
                throw new IllegalArgumentException("sides must be among " + SIDES + ", not " + sides);
            }
            if (!sides.contains(SERVICES)) {
                throw new IllegalArgumentException("sides must name " + SERVICES + " (the side under test is always read back), not " + sides);
            }
            ignore = ignore == null ? List.of() : List.copyOf(ignore);
            Map<String, List<String>> bySide = new LinkedHashMap<>();
            if (sideIgnore != null) {
                sideIgnore.forEach((side, paths) -> {
                    if (!SIDES.contains(side)) {
                        throw new IllegalArgumentException("ignore names side " + side + "; allowed: " + SIDES);
                    }
                    bySide.put(side, List.copyOf(paths));
                });
            }
            sideIgnore = Collections.unmodifiableMap(bySide);
        }

        /** Both sides, nothing ignored. */
        public ReadBack(String read, String actor, Map<String, String> key) {
            this(read, actor, key, null, null, null);
        }

        /** Both sides. */
        public ReadBack(String read, String actor, Map<String, String> key, List<String> ignore) {
            this(read, actor, key, null, ignore, null);
        }

        /** Nothing ignored on one side only. */
        public ReadBack(String read, String actor, Map<String, String> key, Set<String> sides, List<String> ignore) {
            this(read, actor, key, sides, ignore, null);
        }

        /** The paths left out of the read-back comparison on {@code side}: those of both sides and that side's own. */
        public List<String> ignoreOn(String side) {
            List<String> out = new java.util.ArrayList<>(ignore);
            out.addAll(sideIgnore.getOrDefault(side, List.of()));
            return List.copyOf(out);
        }

        public boolean reads(String side) {
            return sides.contains(side);
        }

        public boolean bothSides() {
            return sides.equals(SIDES);
        }

        /** The actor the read is played as after a step {@code stepActor} played: the table's, or the writer. */
        public String actorFor(String stepActor) {
            return STEP_ACTOR.equals(actor) ? stepActor : actor;
        }

        /** The catalog actor the table names, empty when the read follows the writing step. */
        public Optional<String> fixedActor() {
            return STEP_ACTOR.equals(actor) ? Optional.empty() : Optional.ofNullable(actor);
        }
    }

    private static final Set<String> TOP_KEYS = Set.of("readBack");
    private static final Set<String> ENTRY_KEYS = Set.of("read", "actor", "key", "sides", "ignore");
    private static final String ENTRY_SHAPE = "{read, actor[, key][, sides][, ignore]}";
    private static final String BOTH = "both";
    private static final Set<String> IGNORE_KEYS = Set.of(BOTH, MONOLITH, SERVICES);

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
            problems.add("the file must be a mapping with readBack: {operation: " + ENTRY_SHAPE + "}");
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
                    problems.add(at + " must be " + ENTRY_SHAPE);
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
                Set<String> sides = null;
                if (entry.has("sides")) {
                    if (!entry.get("sides").isArray() || entry.get("sides").isEmpty()) {
                        problems.add(at + ".sides must list at least one of " + SIDES);
                    } else {
                        sides = new java.util.LinkedHashSet<>();
                        for (JsonNode side : entry.get("sides")) {
                            if (!SIDES.contains(side.asText())) {
                                problems.add(at + ".sides names " + side.asText() + "; allowed: " + SIDES);
                            }
                            sides.add(side.asText());
                        }
                        if (!sides.contains(SERVICES)) {
                            problems.add(at + ".sides must name " + SERVICES + ": the side under test is always read back");
                        }
                    }
                }
                // ignore: a list (both sides) or {both: [...], monolith: [...], services: [...]}
                List<String> ignore = new ArrayList<>();
                Map<String, List<String>> sideIgnore = new LinkedHashMap<>();
                if (entry.has("ignore")) {
                    JsonNode ig = entry.get("ignore");
                    if (ig.isArray()) {
                        ignore.addAll(paths(at + ".ignore", ig, problems));
                    } else if (ig.isObject()) {
                        ig.fields().forEachRemaining(f -> {
                            if (!IGNORE_KEYS.contains(f.getKey())) {
                                problems.add(at + ".ignore." + f.getKey() + " is not a side (allowed: " + IGNORE_KEYS + ")");
                            } else if (!f.getValue().isArray()) {
                                problems.add(at + ".ignore." + f.getKey() + " must be a list of JSON paths");
                            } else if (BOTH.equals(f.getKey())) {
                                ignore.addAll(paths(at + ".ignore.both", f.getValue(), problems));
                            } else {
                                sideIgnore.put(f.getKey(), paths(at + ".ignore." + f.getKey(), f.getValue(), problems));
                            }
                        });
                    } else {
                        problems.add(at + ".ignore must be a list of JSON paths, or {both, monolith, services} lists");
                    }
                }
                if (problems.isEmpty()) {
                    entries.put(e.getKey(), new ReadBack(read, actor, key, sides, ignore, sideIgnore));
                }
            }
        }
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException("invalid read-back table " + yaml + ":\n  " + String.join("\n  ", problems));
        }
        return new ReadBackTable(entries, null);
    }

    private static List<String> paths(String at, JsonNode list, List<String> problems) {
        List<String> out = new ArrayList<>();
        for (JsonNode path : list) {
            if (!path.asText().startsWith("$")) {
                problems.add(at + ": " + path.asText() + " must be a JSON path starting with $");
            }
            out.add(path.asText());
        }
        return out;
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

    /** Every read must be an operation the route table of each side it is played on knows, or that side could never play it. */
    public void validate(RouteTable monolith, RouteTable services) {
        List<String> problems = new ArrayList<>();
        entries.forEach((operation, rb) -> {
            if (rb.reads(MONOLITH) && monolith.route(rb.read()).isEmpty()) {
                problems.add(operation + ": read " + rb.read() + " has no monolith route");
            }
            if (rb.reads(SERVICES) && services.route(rb.read()).isEmpty()) {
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
