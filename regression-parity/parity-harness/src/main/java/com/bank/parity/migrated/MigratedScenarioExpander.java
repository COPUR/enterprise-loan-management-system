package com.bank.parity.migrated;

import com.bank.parity.classify.DifferenceClassifier;
import com.bank.parity.classify.IntentionalDifference;
import com.bank.parity.compare.CompareMode;
import com.bank.parity.compare.DifferenceKind;
import com.bank.parity.run.MigratedRun;
import com.bank.parity.scenario.MigratedSpec;
import com.bank.parity.scenario.Scenario;
import com.bank.parity.scenario.Step;
import com.bank.parity.target.Target;
import com.fasterxml.jackson.databind.JsonNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Turns a migrated spec into a concrete scenario (section 1.5): runs each read's projection against the
 * snapshot, samples the keys, and writes one step per (read, key) with id {@code <operation suffix>@<key>} and
 * the key as the path variable. The monolith side is a {@link ProjectionTarget}; the services side stays the
 * normal HTTP target, so the runner, normaliser, comparator and registry apply unchanged.
 */
public final class MigratedScenarioExpander {

    /** @param monolith the target that answers the projected rows; the services target is the run's own */
    public record Expanded(Scenario scenario, Target monolith, MigratedRun info) {
    }

    private final ProjectionSource source;
    private final Path catalogDir;
    private final String currency;
    private final String seed;

    /** @param seed the run id, so a sample is reproducible from the report */
    public MigratedScenarioExpander(ProjectionSource source, Path catalogDir, String currency, String seed) {
        this.source = source;
        this.catalogDir = catalogDir;
        this.currency = currency;
        this.seed = seed;
    }

    public Expanded expand(Scenario scenario) {
        MigratedSpec spec = scenario.migrated();
        if (spec == null) {
            throw new IllegalArgumentException(scenario.id() + " is not a migrated scenario");
        }
        Map<String, Map<String, JsonNode>> projections = new LinkedHashMap<>();
        Set<String> keys = new LinkedHashSet<>();
        Map<String, String> snapshot = null;
        // one snapshot for every read of the scenario, so customer.get and customer.credit see the same rows
        Map<Path, ProjectionSource.Projection> all = source.projectAll(
                spec.reads().stream().map(r -> catalogDir.resolve(r.projection())).distinct().toList(), currency);
        for (MigratedSpec.Read read : spec.reads()) {
            ProjectionSource.Projection projection = all.get(catalogDir.resolve(read.projection()));
            projections.put(read.operation(), projection.rows());
            keys.addAll(projection.rows().keySet());
            if (snapshot == null) {
                snapshot = projection.snapshot();
            }
        }
        MigratedRun.Sample sample = SampleSelector.select(new ArrayList<>(keys), spec.sample(), seed);
        List<Step> steps = new ArrayList<>();
        for (MigratedSpec.Read read : spec.reads()) {
            String suffix = read.operation().substring(read.operation().lastIndexOf('.') + 1);
            for (String key : sample.selected()) {
                steps.add(new Step(suffix + "@" + key, read.operation(), read.actor(), Map.of(spec.key(), key), null,
                        Map.of(), CompareMode.STATUS_AND_BODY, spec.ignore(), 200));
            }
        }
        MigratedRun info = new MigratedRun(MigratedRun.LEGACY_ROWS, snapshot == null ? Map.of() : snapshot, sample,
                currency + " (declared; the monolith stores none)");
        return new Expanded(scenario.withSteps(steps), new ProjectionTarget(spec.key(), projections), info);
    }

    /**
     * Catalog checks a run must pass before anything is read: every derived rule exists in the registry and is
     * match-less (approving a rule that also accepts differences must not approve a derivation with it, review m3),
     * every projection file exists, and no rule accepts a STATUS difference on a migrated scenario (a key the
     * service lacks is 200 -> 404, a regression no rule may hide).
     */
    public static void validate(List<Scenario> scenarios, DifferenceClassifier registry, Path catalogDir) {
        List<String> problems = new ArrayList<>();
        Set<String> migratedIds = new LinkedHashSet<>();
        for (Scenario s : scenarios) {
            if (!s.isMigrated()) {
                continue;
            }
            migratedIds.add(s.id());
            s.migrated().derived().forEach((path, rule) -> {
                IntentionalDifference cited = registry.rule(rule);
                if (cited == null) {
                    problems.add(s.id() + ": derived " + path + " cites " + rule + ", which is not in the registry");
                } else if (cited.match() != null) {
                    problems.add(s.id() + ": derived " + path + " cites " + rule + ", which accepts differences through its match;"
                            + " a derived field cites a match-less rule that documents the derivation");
                }
            });
            for (MigratedSpec.Read read : s.migrated().reads()) {
                if (!Files.isRegularFile(catalogDir.resolve(read.projection()))) {
                    problems.add(s.id() + ": projection " + read.projection() + " does not exist under " + catalogDir);
                }
            }
        }
        for (IntentionalDifference rule : registry.rules()) {
            if (rule.match() == null || !rule.match().kinds().contains(DifferenceKind.STATUS)) {
                continue;
            }
            rule.match().scenarios().stream().filter(migratedIds::contains).forEach(id ->
                    problems.add(rule.id() + ": a STATUS rule cannot name migrated scenario " + id
                            + " (a key the service lacks is 200 -> 404, never accepted)"));
        }
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException("migrated scenarios: " + String.join("; ", problems));
        }
    }
}
