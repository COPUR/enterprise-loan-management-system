package com.bank.parity.run;

import com.bank.parity.auth.ActorRegistry;
import com.bank.parity.classify.DifferenceClassifier;
import com.bank.parity.classify.Verdict;
import com.bank.parity.scenario.Scenario;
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
     * {@code intentional-differences.yaml}, {@code ignore.yaml} and {@code scenarios/*.yaml}.
     */
    public record Catalog(RouteTable monolithRoutes, RouteTable serviceRoutes, ActorRegistry actors,
                          DifferenceClassifier classifier, List<String> ignoredPaths,
                          List<String> maskedPaths, List<String> unorderedPaths) {

        @JsonIgnoreProperties(ignoreUnknown = true)
        record IgnoreModel(List<String> ignore, List<String> mask, List<String> unordered) {
        }

        public Catalog(RouteTable monolithRoutes, RouteTable serviceRoutes, ActorRegistry actors,
                       DifferenceClassifier classifier, List<String> ignoredPaths, List<String> maskedPaths) {
            this(monolithRoutes, serviceRoutes, actors, classifier, ignoredPaths, maskedPaths, List.of());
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
            return new Catalog(
                    RouteTable.load(dir.resolve("routes/monolith.yaml")),
                    RouteTable.load(dir.resolve("routes/services.yaml")),
                    ActorRegistry.load(dir.resolve("actors.yaml")),
                    DifferenceClassifier.load(dir.resolve("intentional-differences.yaml")),
                    ignored,
                    masked,
                    unordered);
        }
    }

    private final ScenarioRunner runner;

    public ParityRun(Catalog catalog, Map<String, String> runVariables) {
        this(new ScenarioRunner(catalog.classifier(), catalog.ignoredPaths(), catalog.maskedPaths(),
                catalog.unorderedPaths(), withDefaults(runVariables, java.time.Clock.systemUTC())));
    }

    private ParityRun(ScenarioRunner runner) {
        this.runner = runner;
    }

    /** For an oracle's self-parity run only: {@code sameAs} holds the services to one answer, not the monolith. */
    public ParityRun selfParity() {
        return new ParityRun(runner.withoutUniformChecks());
    }

    /**
     * Run variables every catalog may use. {@code consentExpiry}: midnight UTC 30 days ahead, inside the open
     * finance consent service's 90-day maximum validity and in the future for the monolith, so a consent
     * scenario tests what it names rather than the expiry cap (OF-CON-04 tests the cap itself).
     */
    static Map<String, String> withDefaults(Map<String, String> runVariables, java.time.Clock clock) {
        Map<String, String> vars = new java.util.LinkedHashMap<>(runVariables);
        vars.putIfAbsent("consentExpiry", java.time.LocalDate.now(clock).plusDays(30)
                .atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toString());
        // a consent that expires while the run is going on (LP-09-D13, the first bulkpayments scenario)
        vars.putIfAbsent("consentExpirySoon", clock.instant().plusSeconds(30).toString());
        return vars;
    }

    public List<ScenarioResult> run(List<Scenario> scenarios, Target monolith, Target services,
                                    Consumer<ScenarioResult> progress) {
        List<ScenarioResult> results = new ArrayList<>();
        for (Scenario scenario : scenarios) {
            ScenarioResult result;
            try {
                result = runner.run(scenario, monolith, services);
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
}
