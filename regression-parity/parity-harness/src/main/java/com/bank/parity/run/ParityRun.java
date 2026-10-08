package com.bank.parity.run;

import com.bank.parity.auth.ActorRegistry;
import com.bank.parity.classify.DifferenceClassifier;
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
                          List<String> maskedPaths) {

        @JsonIgnoreProperties(ignoreUnknown = true)
        record IgnoreModel(List<String> ignore, List<String> mask) {
        }

        public static Catalog load(Path dir) {
            List<String> ignored = List.of();
            List<String> masked = List.of();
            Path ignoreFile = dir.resolve("ignore.yaml");
            if (Files.exists(ignoreFile)) {
                try {
                    IgnoreModel model = new ObjectMapper(new YAMLFactory()).readValue(ignoreFile.toFile(), IgnoreModel.class);
                    ignored = model.ignore() == null ? List.of() : model.ignore();
                    masked = model.mask() == null ? List.of() : model.mask();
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
                    masked);
        }
    }

    private final ScenarioRunner runner;

    public ParityRun(Catalog catalog, Map<String, String> runVariables) {
        this.runner = new ScenarioRunner(catalog.classifier(), catalog.ignoredPaths(), catalog.maskedPaths(), runVariables);
    }

    public List<ScenarioResult> run(List<Scenario> scenarios, Target monolith, Target services,
                                    Consumer<ScenarioResult> progress) {
        List<ScenarioResult> results = new ArrayList<>();
        for (Scenario scenario : scenarios) {
            ScenarioResult result = runner.run(scenario, monolith, services);
            progress.accept(result);
            results.add(result);
        }
        return results;
    }
}
