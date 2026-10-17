package com.bank.parity.openfinance;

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

                List<ScenarioResult> results = SelfParity.of(new ParityRun(catalog, Map.of("currency", "USD", "runId", "of-self-parity")))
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

    /**
     * Request to pay (LP-10, context {@code requesttopay}): the same proof for the monolith's PayRequestController.
     * Every LP-10 mapping scenario (S01..S04) and every accepted difference the API can show (D01..D10, D13) has
     * a scenario.
     */
    @Test
    void theRequestToPayMonolithMatchesItselfOnEveryScenario() {
        try (OpenFinanceOracleFixture fixture = new OpenFinanceOracleFixture()) {
            ConfigurableApplicationContext copy = fixture.startOracle();
            try {
                ParityRun.Catalog catalog = ParityRun.Catalog.load(OpenFinanceOracleFixture.CATALOG);
                HttpTarget left = new HttpTarget("monolith", catalog.monolithRoutes(),
                        Map.of("monolith-of", fixture.baseUrl), fixture.issuer);
                HttpTarget right = new HttpTarget("monolith-copy", catalog.monolithRoutes(),
                        Map.of("monolith-of", OpenFinanceOracleFixture.baseUrl(copy)), fixture.issuer);
                List<Scenario> scenarios = ScenarioCatalog.load(OpenFinanceOracleFixture.CATALOG.resolve("scenarios"),
                        "requesttopay", null);

                List<ScenarioResult> results = SelfParity.of(new ParityRun(catalog, Map.of("currency", "USD", "runId", "rtp-self-parity")))
                        .run(scenarios, left, right, r -> { });
                ParityReport.of(results, "rtp-self-parity").write(Path.of("build/self-parity-rtp"));

                assertThat(results).extracting(ScenarioResult::scenarioId).containsExactlyInAnyOrder(
                        "LP-10-S01", "LP-10-S02", "LP-10-S03", "LP-10-S04", "LP-10-D01", "LP-10-D02", "LP-10-D03",
                        "LP-10-D04", "LP-10-D05", "LP-10-D06", "LP-10-D07", "LP-10-D08", "LP-10-D09", "LP-10-D10",
                        "LP-10-D13");
                assertThat(results).extracting(ScenarioResult::alignmentRow).containsOnly("LP-10");
                assertThat(results)
                        .filteredOn(r -> r.verdict() != Verdict.MATCH)
                        .as("see build/self-parity-rtp/parity-report.md")
                        .extracting(r -> r.scenarioId() + " " + r.verdict() + " " + r.note())
                        .isEmpty();
            } finally {
                copy.close();
            }
        }
    }

    /**
     * Recurring mandates (LP-08, context {@code recurringmandates}): the same proof for the monolith's
     * RecurringPaymentController, with the PSU's consent set up through the monolith's consent capability. Every
     * statement of the service's REGRESSION_MAPPING.md the API can show has a scenario (S01..S04, D01..D13), plus the
     * two later service changes the mapping does not list (U01, U02).
     */
    @Test
    void theRecurringMandatesMonolithMatchesItselfOnEveryScenario() {
        try (OpenFinanceOracleFixture fixture = new OpenFinanceOracleFixture()) {
            ConfigurableApplicationContext copy = fixture.startOracle();
            try {
                ParityRun.Catalog catalog = ParityRun.Catalog.load(OpenFinanceOracleFixture.CATALOG);
                HttpTarget left = new HttpTarget("monolith", catalog.monolithRoutes(),
                        Map.of("monolith-of", fixture.baseUrl), fixture.issuer);
                HttpTarget right = new HttpTarget("monolith-copy", catalog.monolithRoutes(),
                        Map.of("monolith-of", OpenFinanceOracleFixture.baseUrl(copy)), fixture.issuer);
                List<Scenario> scenarios = ScenarioCatalog.load(OpenFinanceOracleFixture.CATALOG.resolve("scenarios"),
                        "recurringmandates", null);

                List<ScenarioResult> results = SelfParity.of(new ParityRun(catalog, Map.of("currency", "USD", "runId", "vrp-self-parity")))
                        .run(scenarios, left, right, r -> { });
                ParityReport.of(results, "vrp-self-parity").write(Path.of("build/self-parity-vrp"));

                assertThat(results).extracting(ScenarioResult::scenarioId).containsExactlyInAnyOrder(
                        "LP-08-S01", "LP-08-S02", "LP-08-S03", "LP-08-S04", "LP-08-D01", "LP-08-D02", "LP-08-D03",
                        "LP-08-D04", "LP-08-D05", "LP-08-D06", "LP-08-D07", "LP-08-D08", "LP-08-D09", "LP-08-D10",
                        "LP-08-D11", "LP-08-D12", "LP-08-D13", "LP-08-U01", "LP-08-U02");
                assertThat(results).extracting(ScenarioResult::alignmentRow).containsOnly("LP-08");
                assertThat(results)
                        .filteredOn(r -> r.verdict() != Verdict.MATCH)
                        .as("see build/self-parity-vrp/parity-report.md")
                        .extracting(r -> r.scenarioId() + " " + r.verdict() + " " + r.note())
                        .isEmpty();
            } finally {
                copy.close();
            }
        }
    }

    /**
     * Bulk payments (LP-09, context {@code bulkpayments}): the same proof for the monolith's BulkPaymentsController,
     * whose uploads use its own seeded consents (the monolith routes replace Data.ConsentId). Every statement of the
     * mapping the API can show has a scenario (S01..S03, D01..D14), plus the unlisted change U01. Steps with pauseMs
     * wait for the service's processor and for D13's consent to expire, so this test takes about a minute.
     */
    @Test
    void theBulkPaymentsMonolithMatchesItselfOnEveryScenario() {
        try (OpenFinanceOracleFixture fixture = new OpenFinanceOracleFixture()) {
            ConfigurableApplicationContext copy = fixture.startOracle();
            try {
                ParityRun.Catalog catalog = ParityRun.Catalog.load(OpenFinanceOracleFixture.CATALOG);
                HttpTarget left = new HttpTarget("monolith", catalog.monolithRoutes(),
                        Map.of("monolith-of", fixture.baseUrl), fixture.issuer);
                HttpTarget right = new HttpTarget("monolith-copy", catalog.monolithRoutes(),
                        Map.of("monolith-of", OpenFinanceOracleFixture.baseUrl(copy)), fixture.issuer);
                List<Scenario> scenarios = ScenarioCatalog.load(OpenFinanceOracleFixture.CATALOG.resolve("scenarios"),
                        "bulkpayments", null);

                List<ScenarioResult> results = SelfParity.of(new ParityRun(catalog, Map.of("currency", "USD", "runId", "bulk-self-parity")))
                        .run(scenarios, left, right, r -> { });
                ParityReport.of(results, "bulk-self-parity").write(Path.of("build/self-parity-bulk"));

                assertThat(results).extracting(ScenarioResult::scenarioId).containsExactlyInAnyOrder(
                        "LP-09-S01", "LP-09-S02", "LP-09-S03", "LP-09-D01", "LP-09-D02", "LP-09-D03", "LP-09-D04",
                        "LP-09-D05", "LP-09-D06", "LP-09-D07", "LP-09-D08", "LP-09-D09", "LP-09-D10", "LP-09-D11",
                        "LP-09-D12", "LP-09-D13", "LP-09-D14", "LP-09-U01");
                assertThat(results).extracting(ScenarioResult::alignmentRow).containsOnly("LP-09");
                assertThat(results)
                        .filteredOn(r -> r.verdict() != Verdict.MATCH)
                        .as("see build/self-parity-bulk/parity-report.md")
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
