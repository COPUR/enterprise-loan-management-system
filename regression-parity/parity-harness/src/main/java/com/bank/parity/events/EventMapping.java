package com.bank.parity.events;

import com.bank.parity.json.JsonPaths;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * {@code catalog/events.yaml} (ADR-029 section 2.3): which contexts compare domain events ({@code compareIn}), which
 * of them have a monolith side that records nothing ({@code monolithEmitsNone}), and for each neutral event name the
 * monolith class and basis, the service's public type, the key path and the field paths per side. Strict: unknown
 * keys, a type mapped twice, a conversion other than {@code decimal}, an unknown context in {@code compareIn} and a
 * {@code monolithEmitsNone} context outside {@code compareIn} fail the load.
 */
public final class EventMapping {

    /** A side's type; {@code basis} is {@code registered} or {@code published} on the monolith, null on the service. */
    public record Side(String type, String basis) {
    }

    /** Field paths per side; {@code as} is null or {@code decimal} (BigDecimal plain string, scale kept). */
    public record Field(String monolith, String service, String as) {
    }

    /** @param monolith null when the monolith emits nothing for this fact ({@code monolith: none}) */
    public record Spec(String name, Side monolith, Side service, String monolithKey, String serviceKey,
                       Map<String, Field> fields) {
        public Spec {
            fields = Collections.unmodifiableMap(new LinkedHashMap<>(fields));
        }
    }

    /** A window mapped to neutral events, plus the recorded types the mapping does not know (never skipped). */
    public record Mapped(List<NeutralEvent> events, List<String> unmappedTypes) {
        public Mapped {
            events = List.copyOf(events);
            unmappedTypes = List.copyOf(unmappedTypes);
        }
    }

    private static final Set<String> TOP_KEYS = Set.of("compareIn", "monolithEmitsNone", "events");
    private static final Set<String> EVENT_KEYS = Set.of("monolith", "service", "key", "fields");
    private static final Set<String> SIDE_KEYS = Set.of("type", "basis");
    private static final Set<String> KEY_KEYS = Set.of("monolith", "service");
    private static final Set<String> FIELD_KEYS = Set.of("monolith", "service", "as");
    private static final Set<String> BASES = Set.of("registered", "published");
    private static final String DECIMAL = "decimal";
    private static final String NONE = "none";

    private final Set<String> compareIn;
    private final Set<String> monolithEmitsNone;
    private final Map<String, Spec> events;
    private final Map<String, String> monolithTypes = new HashMap<>();
    private final Map<String, String> serviceTypes = new HashMap<>();

    private EventMapping(Set<String> compareIn, Set<String> monolithEmitsNone, Map<String, Spec> events) {
        this.compareIn = Collections.unmodifiableSet(new LinkedHashSet<>(compareIn));
        this.monolithEmitsNone = Collections.unmodifiableSet(new LinkedHashSet<>(monolithEmitsNone));
        this.events = Collections.unmodifiableMap(new LinkedHashMap<>(events));
        events.values().forEach(spec -> {
            if (spec.monolith() != null) {
                monolithTypes.put(spec.monolith().type(), spec.name());
            }
            serviceTypes.put(spec.service().type(), spec.name());
        });
    }

    public static EventMapping load(Path yaml) {
        return load(yaml, null);
    }

    /** @param knownContexts the contexts the scenario catalog declares; null skips the check */
    public static EventMapping load(Path yaml, Set<String> knownContexts) {
        JsonNode root;
        try {
            root = new ObjectMapper(new YAMLFactory()).enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                    .readTree(yaml.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read events mapping " + yaml, e);
        }
        List<String> problems = new ArrayList<>();
        Set<String> compareIn = new LinkedHashSet<>();
        Set<String> monolithEmitsNone = new LinkedHashSet<>();
        Map<String, Spec> events = new LinkedHashMap<>();
        if (root == null || !root.isObject()) {
            problems.add("the file must be a mapping with compareIn and events");
        } else {
            unknownKeys("", root, TOP_KEYS, problems);
            JsonNode contexts = root.get("compareIn");
            if (contexts == null || !contexts.isArray()) {
                problems.add("compareIn must list contexts");
            } else {
                contexts.forEach(c -> {
                    if (knownContexts != null && !knownContexts.contains(c.asText())) {
                        problems.add("compareIn names unknown context " + c.asText() + " (known: " + knownContexts + ")");
                    }
                    compareIn.add(c.asText());
                });
            }
            JsonNode silent = root.get("monolithEmitsNone");
            if (silent != null) {
                if (!silent.isArray()) {
                    problems.add("monolithEmitsNone must list contexts");
                } else {
                    silent.forEach(c -> {
                        if (!compareIn.contains(c.asText())) {
                            problems.add("monolithEmitsNone names " + c.asText() + ", which is not in compareIn");
                        }
                        monolithEmitsNone.add(c.asText());
                    });
                }
            }
            JsonNode specs = root.get("events");
            if (specs == null || !specs.isObject()) {
                problems.add("events must be a mapping of neutral names");
            } else {
                Map<String, String> seenMonolith = new HashMap<>();
                Map<String, String> seenService = new HashMap<>();
                Iterator<Map.Entry<String, JsonNode>> it = specs.fields();
                while (it.hasNext()) {
                    Map.Entry<String, JsonNode> e = it.next();
                    Spec spec = readSpec(e.getKey(), e.getValue(), problems);
                    if (spec == null) {
                        continue;
                    }
                    if (spec.monolith() != null) {
                        String other = seenMonolith.put(spec.monolith().type(), spec.name());
                        if (other != null) {
                            problems.add("events." + spec.name() + ": monolith type " + spec.monolith().type()
                                    + " is already mapped by " + other);
                        }
                    }
                    String other = seenService.put(spec.service().type(), spec.name());
                    if (other != null) {
                        problems.add("events." + spec.name() + ": service type " + spec.service().type()
                                + " is already mapped by " + other);
                    }
                    events.put(spec.name(), spec);
                }
            }
        }
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException("invalid events mapping " + yaml + ":\n  " + String.join("\n  ", problems));
        }
        return new EventMapping(compareIn, monolithEmitsNone, events);
    }

    private static Spec readSpec(String name, JsonNode node, List<String> problems) {
        String at = "events." + name;
        if (!node.isObject()) {
            problems.add(at + " must be a mapping");
            return null;
        }
        unknownKeys(at, node, EVENT_KEYS, problems);
        Side monolith = null;
        JsonNode m = node.get("monolith");
        if (m == null) {
            problems.add(at + ".monolith is required (a type and basis, or none)");
        } else if (m.isTextual() && NONE.equals(m.asText())) {
            monolith = null;
        } else if (m.isObject()) {
            unknownKeys(at + ".monolith", m, SIDE_KEYS, problems);
            String type = text(m, "type");
            String basis = text(m, "basis");
            if (type == null) {
                problems.add(at + ".monolith.type is required");
            }
            if (basis == null || !BASES.contains(basis)) {
                problems.add(at + ".monolith.basis must be one of " + BASES);
            }
            monolith = new Side(type, basis);
        } else {
            problems.add(at + ".monolith must be none or {type, basis}");
        }
        JsonNode s = node.get("service");
        Side service = null;
        if (s == null || !s.isObject()) {
            problems.add(at + ".service must be {type}");
        } else {
            unknownKeys(at + ".service", s, Set.of("type"), problems);
            if (text(s, "type") == null) {
                problems.add(at + ".service.type is required");
            }
            service = new Side(text(s, "type"), null);
        }
        JsonNode k = node.get("key");
        String monolithKey = null;
        String serviceKey = null;
        if (k == null || !k.isObject()) {
            problems.add(at + ".key must be {monolith, service} paths");
        } else {
            unknownKeys(at + ".key", k, KEY_KEYS, problems);
            monolithKey = path(at + ".key.monolith", text(k, "monolith"), problems);
            serviceKey = path(at + ".key.service", text(k, "service"), problems);
            if (serviceKey == null) {
                problems.add(at + ".key.service is required");
            }
            if (monolith != null && monolithKey == null) {
                problems.add(at + ".key.monolith is required unless monolith is none");
            }
            if (monolith == null && monolithKey != null) {
                problems.add(at + ".key.monolith is meaningless when monolith is none");
            }
        }
        Map<String, Field> fields = new LinkedHashMap<>();
        JsonNode f = node.get("fields");
        if (f != null) {
            if (!f.isObject()) {
                problems.add(at + ".fields must be a mapping");
            } else {
                Iterator<Map.Entry<String, JsonNode>> it = f.fields();
                while (it.hasNext()) {
                    Map.Entry<String, JsonNode> e = it.next();
                    String fat = at + ".fields." + e.getKey();
                    if (!e.getValue().isObject()) {
                        problems.add(fat + " must be {monolith, service[, as]}");
                        continue;
                    }
                    unknownKeys(fat, e.getValue(), FIELD_KEYS, problems);
                    String as = text(e.getValue(), "as");
                    if (as != null && !DECIMAL.equals(as)) {
                        problems.add(fat + ".as must be " + DECIMAL + ", not " + as);
                    }
                    String mp = path(fat + ".monolith", text(e.getValue(), "monolith"), problems);
                    String sp = path(fat + ".service", text(e.getValue(), "service"), problems);
                    if (sp == null) {
                        problems.add(fat + ".service is required");
                    }
                    if (monolith != null && mp == null) {
                        problems.add(fat + ".monolith is required unless monolith is none");
                    }
                    fields.put(e.getKey(), new Field(mp, sp, as));
                }
            }
        }
        return new Spec(name, monolith, service, monolithKey, serviceKey, fields);
    }

    private static String path(String at, String value, List<String> problems) {
        if (value != null && !value.startsWith("$")) {
            problems.add(at + " must be a JSON path starting with $, not " + value);
            return null;
        }
        return value;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static void unknownKeys(String at, JsonNode node, Set<String> allowed, List<String> problems) {
        node.fieldNames().forEachRemaining(key -> {
            if (!allowed.contains(key)) {
                problems.add((at.isEmpty() ? "" : at + ".") + key + " is not a known key (allowed: " + allowed + ")");
            }
        });
    }

    public Set<String> compareIn() {
        return compareIn;
    }

    public boolean compares(String context) {
        return compareIn.contains(context);
    }

    /**
     * Whether the monolith side of {@code context} records nothing at all ({@code monolithEmitsNone}): the
     * open-finance oracle's capabilities have no event class, so their service events are compared against an
     * empty window, whatever the oracle recorder answers.
     */
    public boolean monolithEmitsNone(String context) {
        return monolithEmitsNone.contains(context);
    }

    public Set<String> monolithEmitsNoneIn() {
        return monolithEmitsNone;
    }

    public Map<String, Spec> events() {
        return events;
    }

    /**
     * The mapping for an oracle's self-parity run, where the "services" side is a second copy of the monolith:
     * every service side becomes the monolith side (type, key and field paths), and events the monolith never
     * emits are dropped, since a copy of the monolith cannot emit them either.
     */
    public EventMapping forSelfParity() {
        Map<String, Spec> self = new LinkedHashMap<>();
        events.values().stream().filter(spec -> spec.monolith() != null).forEach(spec -> {
            Map<String, Field> fields = new LinkedHashMap<>();
            spec.fields().forEach((name, f) -> fields.put(name, new Field(f.monolith(), f.monolith(), f.as())));
            self.put(spec.name(), new Spec(spec.name(), spec.monolith(), spec.monolith(), spec.monolithKey(),
                    spec.monolithKey(), fields));
        });
        return new EventMapping(compareIn, monolithEmitsNone, self);
    }

    /** The neutral name of a recorded type on one side, or empty when the mapping does not know it. */
    public Optional<String> nameOf(Origin origin, String type) {
        return Optional.ofNullable((origin == Origin.MONOLITH ? monolithTypes : serviceTypes).get(type));
    }

    /** Maps a window in recording order; types the mapping does not know are listed, never dropped. */
    public Mapped map(Origin origin, List<RecordedEvent> window) {
        List<NeutralEvent> out = new ArrayList<>();
        List<String> unmapped = new ArrayList<>();
        for (RecordedEvent recorded : window) {
            Optional<String> name = nameOf(origin, recorded.type());
            if (name.isEmpty()) {
                unmapped.add(recorded.type());
                continue;
            }
            Spec spec = events.get(name.get());
            String keyPath = origin == Origin.MONOLITH ? spec.monolithKey() : spec.serviceKey();
            String key = JsonPaths.read(recorded.payload(), keyPath).map(JsonNode::asText).orElse(null);
            Map<String, JsonNode> fields = new LinkedHashMap<>();
            spec.fields().forEach((field, paths) -> {
                String path = origin == Origin.MONOLITH ? paths.monolith() : paths.service();
                JsonPaths.read(recorded.payload(), path).ifPresent(value -> fields.put(field, convert(value, paths.as())));
            });
            out.add(new NeutralEvent(spec.name(), key, fields, recorded.seq(), recorded.basis()));
        }
        return new Mapped(out, unmapped);
    }

    /** {@code decimal}: the BigDecimal plain string, so 10000.00 (number) and "10000.00" agree and "10000.0000" differs. */
    private static JsonNode convert(JsonNode value, String as) {
        if (!DECIMAL.equals(as) || value.isNull()) {
            return value.deepCopy();
        }
        try {
            return JsonNodeFactory.instance.textNode(new BigDecimal(value.asText()).toPlainString());
        } catch (NumberFormatException e) {
            return value.deepCopy();
        }
    }
}
