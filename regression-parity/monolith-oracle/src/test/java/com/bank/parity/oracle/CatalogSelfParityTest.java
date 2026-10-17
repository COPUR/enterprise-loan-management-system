package com.bank.parity.oracle;

import com.bank.parity.classify.Verdict;
import com.bank.parity.report.ParityReport;
import com.bank.parity.run.ParityRun;
import com.bank.parity.run.ScenarioResult;
import com.bank.parity.run.SelfParity;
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
 * Plays the whole catalog against two independent oracle instances. Proves three things at once: every
 * {@code expectStatus} in the catalog is what the monolith really answers, every capture path exists, and
 * the normaliser leaves no run-to-run noise (two identical systems must compare as MATCH everywhere).
 */
class CatalogSelfParityTest {

    /** The contexts open-finance-oracle's CatalogSelfParityTest plays. */
    private static final java.util.Set<String> OPEN_FINANCE_ORACLE_CONTEXTS =
            java.util.Set.of("openfinance", "requesttopay", "recurringmandates", "bulkpayments");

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

                // migrated scenarios (LN-M01, CU-M01) read legacy rows through --monolith-db, never an oracle
                List<Scenario> all = ScenarioCatalog.load(OracleFixture.CATALOG.resolve("scenarios")).stream()
                        .filter(s -> !s.isMigrated()).toList();
                // a scenario plays wholly against one oracle: one with steps on both would drop out of both
                // self-parity runs, so it is refused here instead of being skipped silently
                assertThat(all).filteredOn(s -> monolithSteps(catalog, s) > 0 && monolithSteps(catalog, s) < s.steps().size())
                        .extracting(Scenario::id).as("scenarios mixing monolith and monolith-of steps").isEmpty();
                // a scenario wholly on monolith-of is played only by open-finance-oracle's self-parity tests, which
                // select these contexts; anywhere else it would be played by neither oracle
                assertThat(all).filteredOn(s -> monolithSteps(catalog, s) == 0 && !OPEN_FINANCE_ORACLE_CONTEXTS.contains(s.context()))
                        .extracting(Scenario::id).as("monolith-of scenarios outside the open finance oracle's contexts").isEmpty();
                List<ScenarioResult> results = SelfParity.of(new ParityRun(catalog, Map.of("currency", "USD", "runId", "self-parity")))
                        .run(all.stream()
                                // contexts routed to monolith-of (open finance, request to pay, mandates...) run
                                // against their own oracle (open-finance-oracle's self-parity tests)
                                .filter(s -> monolithSteps(catalog, s) == s.steps().size())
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

    /** Steps routed to the monolith oracle; an unrouted operation counts here so that it fails the run. */
    private static long monolithSteps(ParityRun.Catalog catalog, Scenario s) {
        return s.steps().stream().filter(st -> catalog.monolithRoutes().route(st.operation())
                .map(r -> "monolith".equals(r.service())).orElse(true)).count();
    }
}
