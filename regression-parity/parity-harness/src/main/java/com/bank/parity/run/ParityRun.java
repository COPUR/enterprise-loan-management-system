package com.bank.parity.run;

import com.bank.parity.auth.ActorRegistry;
import com.bank.parity.classify.DifferenceClassifier;
import com.bank.parity.classify.Verdict;
import com.bank.parity.events.EventMapping;
import com.bank.parity.events.EventSource;
import com.bank.parity.events.OutboxStores;
import com.bank.parity.migrated.MigratedScenarioExpander;
import com.bank.parity.scenario.Scenario;
import com.bank.parity.scenario.ScenarioCatalog;
import com.bank.parity.state.ReadBackTable;
import com.bank.parity.target.RouteTable;
import com.bank.parity.target.Target;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Runs a list of scenarios with one catalog configuration. */
public final class ParityRun {

    /**
     * The catalog directory: {@code routes/monolith.yaml}, {@code routes/services.yaml}, {@code actors.yaml},
     * {@code intentional-differences.yaml}, {@code ignore.yaml} and {@code scenarios/*.yaml}; optionally
     * {@code events.yaml} (the event mapping, section 2.2), {@code stores.yaml} (outboxes and the monolith tables a
     * migrated read touches) and {@code state.yaml} (the read-back table, section 3). Each is null when absent.
     */
    public record Catalog(RouteTable monolithRoutes, RouteTable serviceRoutes, ActorRegistry actors,
                          DifferenceClassifier classifier, List<String> ignoredPaths,
                          List<String> maskedPaths, List<String> unorderedPaths,
                          EventMapping events, OutboxStores stores, ReadBackTable readBack) {

        @JsonIgnoreProperties(ignoreUnknown = true)
        record IgnoreModel(List<String> ignore, List<String> mask, List<String> unordered) {
        }

        public Catalog(RouteTable monolithRoutes, RouteTable serviceRoutes, ActorRegistry actors,
                       DifferenceClassifier classifier, List<String> ignoredPaths, List<String> maskedPaths) {
            this(monolithRoutes, serviceRoutes, actors, classifier, ignoredPaths, maskedPaths, List.of());
        }

        public Catalog(RouteTable monolithRoutes, RouteTable serviceRoutes, ActorRegistry actors,
                       DifferenceClassifier classifier, List<String> ignoredPaths, List<String> maskedPaths,
                       List<String> unorderedPaths) {
            this(monolithRoutes, serviceRoutes, actors, classifier, ignoredPaths, maskedPaths, unorderedPaths, null, null, null);
        }

        public static Catalog load(Path dir) {
            List<String> ignored = List.of();
            List<String> masked = List.of();
            List<String> unordered = List.of();
            Path ignoreFile = dir.resolve("ignore.yaml");
            if (Files.exists(ignoreFile)) {
                try {
                    IgnoreModel model = new ObjectMapper(new YAMLFactory()).readValue(ignoreFile.toFile(), IgnoreModel.class);
                    ignored = model.ignore() == null ? List.of() : model.ignore();
                    masked = model.mask() == null ? List.of() : model.mask();
                    unordered = model.unordered() == null ? List.of() : model.unordered();
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
            RouteTable monolith = RouteTable.load(dir.resolve("routes/monolith.yaml"));
            RouteTable services = RouteTable.load(dir.resolve("routes/services.yaml"));
            DifferenceClassifier classifier = DifferenceClassifier.load(dir.resolve("intentional-differences.yaml"));
            Path scenarioDir = dir.resolve("scenarios");
            EventMapping events = null;
            if (Files.exists(dir.resolve("events.yaml"))) {
                events = EventMapping.load(dir.resolve("events.yaml"), ScenarioCatalog.contexts(scenarioDir).keySet());
            }
            OutboxStores stores = Files.exists(dir.resolve("stores.yaml")) ? OutboxStores.load(dir.resolve("stores.yaml")) : null;
            ReadBackTable readBack = null;
            if (Files.exists(dir.resolve("state.yaml"))) {
                readBack = ReadBackTable.load(dir.resolve("state.yaml")).withRoutes(monolith, services);
            }
            if (Files.isDirectory(scenarioDir)) {
                // derived rules, projection files and STATUS rules on migrated scenarios: a setup error, found before any run
                MigratedScenarioExpander.validate(ScenarioCatalog.load(scenarioDir), classifier, dir);
            }
            return new Catalog(monolith, services, ActorRegistry.load(dir.resolve("actors.yaml")), classifier,
                    ignored, masked, unordered, events, stores, readBack);
        }
    }

    /** A migrated scenario needs the legacy rows: without them it is NOT_RUNNABLE with this note. */
    static final String NEEDS_MONOLITH_DB = "migrated scenario: the legacy rows need --monolith-db (read through the reviewed projection)";

    private final ScenarioRunner runner;
    /** The runner for migrated scenarios: the same, with the monolith events taken from the legacy rows (none). */
    private final ScenarioRunner migratedRunner;
    private final MigratedScenarioExpander expander;

    /** Applies the catalog's read-back table when it ships one (state.yaml). */
    public ParityRun(Catalog catalog, Map<String, String> runVariables) {
        this(withCatalog(catalog, new ScenarioRunner(catalog.classifier(), catalog.ignoredPaths(), catalog.maskedPaths(),
                catalog.unorderedPaths(), withDefaults(runVariables, java.time.Clock.systemUTC()))), null, null);
    }

    private ParityRun(ScenarioRunner runner, ScenarioRunner migratedRunner, MigratedScenarioExpander expander) {
        this.runner = runner;
        this.migratedRunner = migratedRunner == null ? runner : migratedRunner;
        this.expander = expander;
    }

    private static ScenarioRunner withCatalog(Catalog catalog, ScenarioRunner runner) {
        return catalog.readBack() == null ? runner : runner.withReadBack(catalog.readBack());
    }

    /**
     * For an oracle's self-parity run only: {@code sameAs} holds the services to one answer, not the monolith, and
     * the services-side expectations and read-back ignores are off. Package-private: the oracle test modules reach
     * it through the test fixture {@code SelfParity}; the CLI cannot produce such a report (round-12 re-check, r5).
     */
    ParityRun selfParity() {
        return new ParityRun(runner.withoutUniformChecks(), migratedRunner.withoutUniformChecks(), expander);
    }

    /** The same run comparing domain events per step from both sides' recordings (ADR-029 section 2.3). */
    public ParityRun withEvents(EventMapping mapping, EventSource monolith, EventSource services, long settleMs) {
        return new ParityRun(runner.withEvents(mapping, monolith, services, settleMs),
                migratedRunner.withEvents(mapping, EventSource.empty(MigratedRun.LEGACY_ROWS), services, settleMs), expander);
    }

    /** The same run reading each side's stored state back after every 2xx money-moving command (section 3). */
    public ParityRun withReadBack(ReadBackTable table) {
        return new ParityRun(runner.withReadBack(table), migratedRunner.withReadBack(table), expander);
    }

    /** The same run playing migrated scenarios against the legacy rows the expander projects (section 1.5). */
    public ParityRun withMigrated(MigratedScenarioExpander expander) {
        return new ParityRun(runner, migratedRunner, expander);
    }

    /**
     * Run variables every catalog may use. {@code consentExpiry}: midnight UTC 30 days ahead, inside the open
     * finance consent service's 365-day maximum validity and in the future for the monolith, so a consent
     * scenario tests what it names rather than the expiry cap (OF-CON-04 tests the cap itself).
     * {@code consentExpiryLong}: midnight UTC 200 days ahead, past the cap the service had before (90 days) and inside
     * the current one, so OF-CON-04/expiry-within-365-days shows a service still refusing at 90 days as a regression.
     * {@code consentExpiryBeyondCap}: midnight UTC 367 days ahead, past the 365-day cap for a step played on the day the
     * run starts or the next (366 days would fall inside the cap once the run crosses midnight UTC), so
     * OF-CON-04/expiry-367-days shows a service with no cap (it writes a Created) as a regression.
     */
    static Map<String, String> withDefaults(Map<String, String> runVariables, java.time.Clock clock) {
        Map<String, String> vars = new java.util.LinkedHashMap<>(runVariables);
        vars.putIfAbsent("consentExpiry", java.time.LocalDate.now(clock).plusDays(30)
                .atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toString());
        vars.putIfAbsent("consentExpiryLong", java.time.LocalDate.now(clock).plusDays(200)
                .atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toString());
        vars.putIfAbsent("consentExpiryBeyondCap", java.time.LocalDate.now(clock).plusDays(367)
                .atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toString());
        return vars;
    }

    public List<ScenarioResult> run(List<Scenario> scenarios, Target monolith, Target services,
                                    Consumer<ScenarioResult> progress) {
        List<ScenarioResult> results = new ArrayList<>();
        for (Scenario scenario : scenarios) {
            ScenarioResult result;
            try {
                result = scenario.isMigrated() ? runMigrated(scenario, services) : runner.run(scenario, monolith, services);
            } catch (RuntimeException e) {
                // one broken scenario must not lose the report of the others
                result = new ScenarioResult(scenario.id(), scenario.context(), scenario.title(), scenario.alignmentRow(),
                        Verdict.ERROR, List.of(), e.getClass().getSimpleName() + ": " + e.getMessage());
            }
            progress.accept(result);
            results.add(result);
        }
        return results;
    }

    private ScenarioResult runMigrated(Scenario scenario, Target services) {
        if (expander == null) {
            return new ScenarioResult(scenario.id(), scenario.context(), scenario.title(), scenario.alignmentRow(),
                    Verdict.NOT_RUNNABLE, List.of(), NEEDS_MONOLITH_DB);
        }
        MigratedScenarioExpander.Expanded expanded = expander.expand(scenario);
        if (expanded.scenario().steps().isEmpty()) {
            // a projection with no rows (wrong --monolith-db, a snapshot before the load, an empty table) cannot be
            // "proven" against nothing (review B1): NOT_RUNNABLE, which fails every gate, with the snapshot named
            return new ScenarioResult(scenario.id(), scenario.context(), scenario.title(), scenario.alignmentRow(),
                    Verdict.NOT_RUNNABLE, List.of(), "migrated scenario: the projection returned 0 rows at snapshot "
                    + expanded.info().snapshot() + " (wrong --monolith-db, a snapshot taken before the load, or empty tables);"
                    + " nothing was compared", new Coverage(Coverage.Facet.notCompared("no step was played"),
                    Coverage.Facet.notCompared("no step was played"))).withMigrated(expanded.info());
        }
        return migratedRunner.run(expanded.scenario(), expanded.monolith(), services).withMigrated(expanded.info());
    }
}
