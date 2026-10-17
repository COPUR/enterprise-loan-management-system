package com.bank.parity.events;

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
 * {@code catalog/stores.yaml} (design section 2.2): the outbox table and sequence column per service id, and the
 * monolith tables a migrated read touches (the read-only guard refuses a role that can INSERT into them).
 */
public final class OutboxStores {

    /** @param fanOut service ids this service writes through (review M2); their outboxes are read on every step too */
    public record Outbox(String table, String seq, List<String> fanOut) {
        public Outbox {
            fanOut = fanOut == null ? List.of() : List.copyOf(fanOut);
        }

        public Outbox(String table, String seq) {
            this(table, seq, List.of());
        }
    }

    private static final Set<String> TOP_KEYS = Set.of("monolith", "outboxes");
    private static final Set<String> OUTBOX_KEYS = Set.of("outbox", "seq", "fanOut");

    private final List<String> monolithReadTables;
    private final Map<String, Outbox> outboxes;

    private OutboxStores(List<String> monolithReadTables, Map<String, Outbox> outboxes) {
        this.monolithReadTables = List.copyOf(monolithReadTables);
        this.outboxes = Collections.unmodifiableMap(new LinkedHashMap<>(outboxes));
    }

    public static OutboxStores of(List<String> monolithReadTables, Map<String, Outbox> outboxes) {
        return new OutboxStores(monolithReadTables, outboxes);
    }

    public static OutboxStores load(Path yaml) {
        JsonNode root;
        try {
            root = new ObjectMapper(new YAMLFactory()).readTree(yaml.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read stores " + yaml, e);
        }
        List<String> problems = new ArrayList<>();
        List<String> tables = new ArrayList<>();
        Map<String, Outbox> outboxes = new LinkedHashMap<>();
        if (root == null || !root.isObject()) {
            problems.add("the file must be a mapping with monolith and outboxes");
        } else {
            root.fieldNames().forEachRemaining(k -> {
                if (!TOP_KEYS.contains(k)) {
                    problems.add(k + " is not a known key (allowed: " + TOP_KEYS + ")");
                }
            });
            JsonNode monolith = root.get("monolith");
            if (monolith != null) {
                monolith.fieldNames().forEachRemaining(k -> {
                    if (!k.equals("readTables")) {
                        problems.add("monolith." + k + " is not a known key (allowed: [readTables])");
                    }
                });
                JsonNode read = monolith.get("readTables");
                if (read != null) {
                    read.forEach(t -> tables.add(checked(t.asText(), "monolith.readTables", problems)));
                }
            }
            JsonNode ob = root.get("outboxes");
            if (ob == null || !ob.isObject()) {
                problems.add("outboxes must map service ids to {outbox, seq}");
            } else {
                Iterator<Map.Entry<String, JsonNode>> it = ob.fields();
                while (it.hasNext()) {
                    Map.Entry<String, JsonNode> e = it.next();
                    String at = "outboxes." + e.getKey();
                    if (!e.getValue().isObject()) {
                        problems.add(at + " must be {outbox, seq}");
                        continue;
                    }
                    e.getValue().fieldNames().forEachRemaining(k -> {
                        if (!OUTBOX_KEYS.contains(k)) {
                            problems.add(at + "." + k + " is not a known key (allowed: " + OUTBOX_KEYS + ")");
                        }
                    });
                    String table = e.getValue().hasNonNull("outbox") ? e.getValue().get("outbox").asText() : null;
                    String seq = e.getValue().hasNonNull("seq") ? e.getValue().get("seq").asText() : "created_seq";
                    if (table == null) {
                        problems.add(at + ".outbox is required");
                        continue;
                    }
                    List<String> fanOut = new ArrayList<>();
                    JsonNode fo = e.getValue().get("fanOut");
                    if (fo != null) {
                        if (!fo.isArray()) {
                            problems.add(at + ".fanOut must list service ids");
                        } else {
                            fo.forEach(t -> fanOut.add(t.asText()));
                        }
                    }
                    outboxes.put(e.getKey(), new Outbox(checked(table, at + ".outbox", problems), checked(seq, at + ".seq", problems), fanOut));
                }
                outboxes.forEach((id, o) -> o.fanOut().stream().filter(t -> !outboxes.containsKey(t)).forEach(t ->
                        problems.add("outboxes." + id + ".fanOut names " + t + ", which has no outbox here")));
            }
        }
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException("invalid stores " + yaml + ":\n  " + String.join("\n  ", problems));
        }
        return new OutboxStores(tables, outboxes);
    }

    private static String checked(String name, String at, List<String> problems) {
        try {
            return ReadOnlyGuard.table(name);
        } catch (IllegalArgumentException e) {
            problems.add(at + ": " + e.getMessage());
            return name;
        }
    }

    public List<String> monolithReadTables() {
        return monolithReadTables;
    }

    public Optional<Outbox> outbox(String serviceId) {
        return Optional.ofNullable(outboxes.get(serviceId));
    }

    public Map<String, Outbox> outboxes() {
        return outboxes;
    }

    /**
     * The outboxes a run calling {@code services} can write to: each called service's own outbox and, transitively,
     * every outbox it fans out to; in call order, each id once. A called service without an outbox contributes none.
     */
    public List<String> reachableFrom(Set<String> services) {
        List<String> out = new ArrayList<>();
        java.util.ArrayDeque<String> queue = new java.util.ArrayDeque<>();
        services.stream().sorted().filter(outboxes::containsKey).forEach(queue::add);
        while (!queue.isEmpty()) {
            String id = queue.poll();
            if (out.contains(id)) {
                continue;
            }
            out.add(id);
            outboxes.get(id).fanOut().stream().filter(t -> !out.contains(t)).forEach(queue::add);
        }
        return out;
    }

    /** Among the outboxes a run calling {@code services} reaches, those that fan out to {@code target} directly (why it is required). */
    public List<String> fannedOutBy(String target, Set<String> services) {
        return reachableFrom(services).stream().filter(id -> outboxes.get(id).fanOut().contains(target)).sorted().toList();
    }
}
