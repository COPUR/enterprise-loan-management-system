package com.bank.parity.oracle;

import com.bank.parity.classify.Verdict;
import com.bank.parity.report.ParityReport;
import com.bank.parity.run.ParityRun;
import com.bank.parity.run.ScenarioResult;
import com.bank.parity.scenario.ScenarioCatalog;
import com.bank.parity.target.HttpTarget;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Plays the whole catalog against two independent oracle instances. Proves three things at once: every
 * {@code expectStatus} in the catalog is what the monolith really answers, every capture path exists, and
 * the normaliser leaves no run-to-run noise (two identical systems must compare as MATCH everywhere).
 */
class CatalogSelfParityTest {

    @Test
    void theMonolithMatchesItselfOnEveryScenario() {
        try (OracleFixture fixture = new OracleFixture()) {
            ConfigurableApplicationContext a = fixture.startOracle();
            ConfigurableApplicationContext b = fixture.startOracle();
            try {
                ParityRun.Catalog catalog = ParityRun.Catalog.load(OracleFixture.CATALOG);
                HttpTarget left = new HttpTarget("monolith", catalog.monolithRoutes(),
                        Map.of("monolith", OracleFixture.baseUrl(a)), fixture.issuer);
                HttpTarget right = new HttpTarget("monolith-copy", catalog.monolithRoutes(),
                        Map.of("monolith", OracleFixture.baseUrl(b)), fixture.issuer);

                List<ScenarioResult> results = new ParityRun(catalog, Map.of("currency", "USD", "runId", "self-parity"))
                        .run(ScenarioCatalog.load(OracleFixture.CATALOG.resolve("scenarios")).stream()
                                // contexts routed to monolith-of (open finance, request to pay, mandates...) run
                                // against their own oracle (open-finance-oracle's self-parity tests)
                                .filter(s -> s.steps().stream().allMatch(st -> catalog.monolithRoutes()
                                        .route(st.operation()).map(r -> "monolith".equals(r.service())).orElse(true)))
                                .toList(), left, right, r -> { });
                ParityReport.of(results, "self-parity").write(Path.of("build/self-parity"));

                assertThat(results).hasSizeGreaterThan(60);
                assertThat(results)
                        .filteredOn(r -> r.verdict() != Verdict.MATCH)
                        .as("see build/self-parity/parity-report.md")
                        .extracting(r -> r.scenarioId() + " " + r.verdict() + " " + r.note())
                        .isEmpty();
            } finally {
                a.close();
                b.close();
            }
        }
    }
}
