package com.bank.parity.openfinance;

import com.bank.parity.classify.Verdict;
import com.bank.parity.report.ParityReport;
import com.bank.parity.run.ParityRun;
import com.bank.parity.run.ScenarioResult;
import com.bank.parity.scenario.Scenario;
import com.bank.parity.scenario.ScenarioCatalog;
import com.bank.parity.target.HttpTarget;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Plays the open finance scenarios (context {@code openfinance}) against two independent open finance oracles,
 * through the monolith routes ({@code monolith-of}) with DPoP-bound tokens and real proofs. Proves that every
 * {@code expectStatus} is what the monolith really answers, that every capture (body and header) exists, and
 * that the normaliser leaves no run-to-run noise: two identical systems must compare as MATCH everywhere.
 */
class CatalogSelfParityTest {

    private static final List<String> ROWS = List.of("OF-01", "OF-02", "OF-03", "OF-04", "OF-05", "OF-06", "OF-07");

    @Test
    void theOpenFinanceMonolithMatchesItselfOnEveryScenario() {
        try (OpenFinanceOracleFixture fixture = new OpenFinanceOracleFixture()) {
            ConfigurableApplicationContext copy = fixture.startOracle();
            try {
                ParityRun.Catalog catalog = ParityRun.Catalog.load(OpenFinanceOracleFixture.CATALOG);
                HttpTarget left = new HttpTarget("monolith", catalog.monolithRoutes(),
                        Map.of("monolith-of", fixture.baseUrl), fixture.issuer);
                HttpTarget right = new HttpTarget("monolith-copy", catalog.monolithRoutes(),
                        Map.of("monolith-of", OpenFinanceOracleFixture.baseUrl(copy)), fixture.issuer);
                List<Scenario> scenarios = ScenarioCatalog.load(OpenFinanceOracleFixture.CATALOG.resolve("scenarios"),
                        "openfinance", null);

                List<ScenarioResult> results = new ParityRun(catalog, Map.of("currency", "USD", "runId", "of-self-parity"))
                        .run(scenarios, left, right, r -> { });
                ParityReport.of(results, "of-self-parity").write(Path.of("build/self-parity"));

                assertThat(results).hasSizeGreaterThan(40);
                assertThat(results).extracting(ScenarioResult::alignmentRow).containsAll(ROWS);
                assertThat(results)
                        .filteredOn(r -> r.verdict() != Verdict.MATCH)
                        .as("see build/self-parity/parity-report.md")
                        .extracting(r -> r.scenarioId() + " " + r.verdict() + " " + r.note())
                        .isEmpty();
            } finally {
                copy.close();
            }
        }
    }

    @Test
    void everyRowCoversHappyPathValidationAuthzAndNotFound() {
        List<Scenario> scenarios = ScenarioCatalog.load(OpenFinanceOracleFixture.CATALOG.resolve("scenarios"),
                "openfinance", null);

        for (String row : ROWS) {
            List<Scenario> ofRow = scenarios.stream().filter(s -> row.equals(s.alignmentRow())).toList();
            for (String tag : List.of("happy-path", "validation", "not-found")) {
                assertThat(ofRow).as(row + " has a " + tag + " scenario").anyMatch(s -> s.tags().contains(tag));
            }
            if (!row.equals("OF-06") && !row.equals("OF-07")) {
                // ATMs and products are public: no authz scenarios there
                assertThat(ofRow).as(row + " has an authz scenario").anyMatch(s -> s.tags().contains("authz"));
            }
        }
    }
}
