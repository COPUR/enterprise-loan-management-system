package com.bank.parity.scenario;

import com.bank.parity.compare.CompareMode;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Loads every {@code *.yaml} under a directory; one file per context. Strict: an unknown key at any level fails
 * the load, so a misspelt guard ({@code expectEvent} for {@code expectEvents}) cannot be dropped silently.
 */
public final class ScenarioCatalog {

    record FileModel(String context, String alignmentRow, List<ScenarioModel> scenarios) {
    }

    record ScenarioModel(String id, String title, List<String> tags, String alignmentRow, List<StepModel> steps,
                         MigratedModel migrated, LinkedHashMap<String, Integer> expectServiceEvents) {
    }

    record MigratedModel(String source, String key, SampleModel sample, List<ReadModel> reads,
                         LinkedHashMap<String, String> derived, List<String> ignore) {
    }

    record SampleModel(@com.fasterxml.jackson.annotation.JsonProperty("all-up-to") Integer allUpTo, Integer size,
                       Boolean minMax) {
    }

    record ReadModel(String operation, String actor, String projection) {
    }

    record StepModel(String id, String operation, String actor, Map<String, String> pathParams, JsonNode body,
                     Map<String, String> capture, CompareMode compare, List<String> ignore, Integer expectStatus,
                     LinkedHashMap<String, String> headers, LinkedHashMap<String, String> query,
                     List<String> compareHeaders, Long pauseMs, String sameAs, List<String> expectEvents,
                     String readBackActor, LinkedHashMap<String, Integer> expectServiceEvents) {
    }

    // money must survive parsing exactly: 10000.555 stays a decimal, never a double
    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory())
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private ScenarioCatalog() {
    }

    public static List<Scenario> load(Path dir) {
        return load(dir, null, null);
    }

    public static List<Scenario> load(Path dir, String context, String scenarioId) {
        return load(dir, context, scenarioId, null);
    }

    /** @param row alignment row filter (e.g. {@code OF-01}); null for all */
    public static List<Scenario> load(Path dir, String context, String scenarioId, String row) {
        List<Scenario> all = new ArrayList<>();
        for (Scenario scenario : loadAll(dir)) {
            if ((context == null || context.equals(scenario.context()))
                    && (scenarioId == null || scenarioId.equals(scenario.id()))
                    && (row == null || row.equals(scenario.alignmentRow()))) {
                all.add(scenario);
            }
        }
        return all;
    }

    /** Every context declared by a scenario file, with its number of scenarios (0 for a placeholder file). */
    public static SortedMap<String, Integer> contexts(Path dir) {
        SortedMap<String, Integer> contexts = new TreeMap<>();
        for (Path file : files(dir)) {
            FileModel model = read(file);
            if (model.context() != null) {
                contexts.merge(model.context(), model.scenarios() == null ? 0 : model.scenarios().size(), Integer::sum);
            }
        }
        return contexts;
    }

    private static List<Path> files(Path dir) {
        try (Stream<Path> walk = Files.walk(dir)) {
            return walk.filter(p -> p.toString().endsWith(".yaml") || p.toString().endsWith(".yml")).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException("cannot list scenarios in " + dir, e);
        }
    }

    private static List<Scenario> loadAll(Path dir) {
        List<Path> files = files(dir);
        List<Scenario> all = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Path file : files) {
            FileModel model = read(file);
            if (model.scenarios() == null) {
                continue;
            }
            for (ScenarioModel s : model.scenarios()) {
                if (!seen.add(s.id())) {
                    throw new IllegalStateException("duplicate scenario id " + s.id() + " in " + file);
                }
                all.add(toScenario(model, s, file));
            }
        }
        return all;
    }

    private static FileModel read(Path file) {
        try {
            return YAML.readValue(file.toFile(), FileModel.class);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read scenario file " + file + ": " + e.getMessage(), e);
        }
    }

    private static Scenario toScenario(FileModel file, ScenarioModel s, Path source) {
        Set<String> tags = s.tags() == null ? Set.of() : new LinkedHashSet<>(s.tags());
        String row = s.alignmentRow() != null ? s.alignmentRow() : file.alignmentRow();
        if (s.migrated() != null) {
            if (s.steps() != null && !s.steps().isEmpty()) {
                throw new IllegalStateException("scenario " + s.id() + " in " + source
                        + " has both migrated and steps; a migrated scenario's steps are expanded per key");
            }
            if (s.expectServiceEvents() != null && !s.expectServiceEvents().isEmpty()) {
                throw new IllegalStateException("scenario " + s.id() + " in " + source
                        + " is a migrated read: it writes nothing, so it cannot expect service events");
            }
            MigratedSpec spec = toMigrated(s.id(), s.migrated(), source);
            return new Scenario(s.id(), file.context(), s.title(), tags, List.of(), row, spec, spec.derived());
        }
        if (s.steps() == null || s.steps().isEmpty()) {
            throw new IllegalStateException("scenario " + s.id() + " in " + source + " has no steps");
        }
        List<Step> steps = new ArrayList<>();
        Set<String> earlier = new HashSet<>();
        int n = 1;
        for (StepModel m : s.steps()) {
            if (m.operation() == null || m.actor() == null) {
                throw new IllegalStateException("scenario " + s.id() + " step " + n + " needs operation and actor");
            }
            String id = m.id() == null ? "step" + n : m.id();
            if (m.sameAs() != null && !earlier.contains(m.sameAs())) {
                throw new IllegalStateException("scenario " + s.id() + " step " + id + ": sameAs " + m.sameAs()
                        + " is not an earlier step in " + source);
            }
            try {
                steps.add(new Step(id, m.operation(), m.actor(), m.pathParams(),
                        m.body(), m.capture(), m.compare(), m.ignore(), m.expectStatus(), m.headers(), m.query(),
                        m.compareHeaders(), m.pauseMs() == null ? 0L : m.pauseMs(), m.sameAs(), m.expectEvents(),
                        m.readBackActor(), m.expectServiceEvents()));
            } catch (IllegalArgumentException e) {
                throw new IllegalStateException("scenario " + s.id() + " in " + source + ": " + e.getMessage(), e);
            }
            earlier.add(id);
            n++;
        }
        try {
            return new Scenario(s.id(), file.context(), s.title(), tags, steps, row, null, null, s.expectServiceEvents());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("scenario " + s.id() + " in " + source + ": " + e.getMessage(), e);
        }
    }

    private static MigratedSpec toMigrated(String id, MigratedModel m, Path source) {
        String at = "scenario " + id + " in " + source + ": migrated.";
        if (!MigratedSpec.MONOLITH_DB.equals(m.source())) {
            throw new IllegalStateException(at + "source must be " + MigratedSpec.MONOLITH_DB);
        }
        if (m.key() == null || m.key().isBlank()) {
            throw new IllegalStateException(at + "key is required");
        }
        if (m.reads() == null || m.reads().isEmpty()) {
            throw new IllegalStateException(at + "reads must list at least one read");
        }
        List<MigratedSpec.Read> reads = new ArrayList<>();
        for (ReadModel r : m.reads()) {
            if (r.operation() == null || r.actor() == null || r.projection() == null) {
                throw new IllegalStateException(at + "reads need operation, actor and projection");
            }
            reads.add(new MigratedSpec.Read(r.operation(), r.actor(), r.projection()));
        }
        MigratedSpec.Sample sample = MigratedSpec.Sample.DEFAULT;
        if (m.sample() != null) {
            sample = new MigratedSpec.Sample(
                    m.sample().allUpTo() == null ? sample.allUpTo() : m.sample().allUpTo(),
                    m.sample().size() == null ? sample.size() : m.sample().size(),
                    m.sample().minMax() == null ? sample.minMax() : m.sample().minMax());
            if (sample.allUpTo() < 0 || sample.size() < 1) {
                throw new IllegalStateException(at + "sample needs all-up-to >= 0 and size >= 1");
            }
        }
        if (m.derived() != null) {
            m.derived().forEach((path, rule) -> {
                if (!path.startsWith("$") || rule == null || rule.isBlank()) {
                    throw new IllegalStateException(at + "derived maps a $ path to a registry rule id, not " + path + ": " + rule);
                }
            });
        }
        return new MigratedSpec(m.source(), m.key(), sample, reads, m.derived(), m.ignore());
    }
}
