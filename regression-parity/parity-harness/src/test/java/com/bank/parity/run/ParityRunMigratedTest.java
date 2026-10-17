package com.bank.parity.run;

import com.bank.parity.classify.Verdict;
import com.bank.parity.json.ExactJson;
import com.bank.parity.migrated.MigratedScenarioExpander;
import com.bank.parity.migrated.ProjectionSource;
import com.bank.parity.scenario.Scenario;
import com.bank.parity.scenario.ScenarioCatalog;
import com.bank.parity.target.Exchange;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Section 1.5: a run expands migrated scenarios through the projection source it was given, or reports why not. */
class ParityRunMigratedTest {

    private static final Path CATALOG = Path.of("src/test/resources/cli-catalog-migrated");
    private static final List<String> KEYS = List.of("11111111-1111-1111-1111-111111111111", "22222222-2222-2222-2222-222222222222");

    private static final ProjectionSource ROWS = (sql, currency) -> {
        Map<String, JsonNode> rows = new LinkedHashMap<>();
        for (String key : KEYS) {
            rows.put(key, ExactJson.parse("{\"loanId\":\"" + key + "\",\"principalAmount\":6000.00,\"currency\":\"" + currency + "\",\"status\":\"DISBURSED\"}"));
        }
        return new ProjectionSource.Projection(rows, Map.of("database", "parity_test", "pg_current_snapshot", "7:7:", "rowCount", "2"));
    };

    private static Scenario migrated() {
        return ScenarioCatalog.load(CATALOG.resolve("scenarios")).getFirst();
    }

    @Test
    void withoutAProjectionSourceAMigratedScenarioIsNotRunnableAndNamesTheFlag() {
        ParityRun.Catalog catalog = ParityRun.Catalog.load(CATALOG);
        FakeTarget services = new FakeTarget("services");

        List<ScenarioResult> results = new ParityRun(catalog, Map.of("currency", "USD", "runId", "r"))
                .run(List.of(migrated()), new FakeTarget("monolith"), services, r -> { });

        assertThat(results).hasSize(1);
        assertThat(results.getFirst().verdict()).isEqualTo(Verdict.NOT_RUNNABLE);
        assertThat(results.getFirst().note()).contains("--monolith-db").contains("legacy rows");
        assertThat(results.getFirst().migrated()).isNull();
        assertThat(services.calls).isEmpty();
    }

    @Test
    void withAProjectionSourceTheLegacyRowsAreReadThroughTheProjectionAndComparedWithTheService() {
        ParityRun.Catalog catalog = ParityRun.Catalog.load(CATALOG);
        FakeTarget services = new FakeTarget("services").on("loan.get", c -> Exchange.of(200, ExactJson.parse(
                "{\"loanId\":\"" + c.pathParams().get("loanId") + "\",\"principalAmount\":6000.00,\"currency\":\"USD\",\"status\":\"DISBURSED\"}")));
        FakeTarget monolith = new FakeTarget("monolith");

        List<ScenarioResult> results = new ParityRun(catalog, Map.of("currency", "USD", "runId", "r"))
                .withMigrated(new MigratedScenarioExpander(ROWS, CATALOG, "USD", "r"))
                .run(List.of(migrated()), monolith, services, r -> { });

        ScenarioResult result = results.getFirst();
        assertThat(result.note()).isNull();
        assertThat(result.verdict()).isEqualTo(Verdict.INTENTIONAL);
        assertThat(result.steps()).extracting(StepResult::stepId).containsExactlyInAnyOrder("get@" + KEYS.get(0), "get@" + KEYS.get(1));
        // the derived status agreed with the backfill mapping and is recorded under its rule, never silent
        assertThat(result.steps().getFirst().differences()).anySatisfy(c -> {
            assertThat(c.difference().path()).isEqualTo("$.status");
            assertThat(c.ruleId()).isEqualTo("INT-LP02-STATUS");
        });
        assertThat(result.migrated()).isNotNull();
        assertThat(result.migrated().monolithSide()).isEqualTo(MigratedRun.LEGACY_ROWS);
        assertThat(result.migrated().snapshot()).containsEntry("pg_current_snapshot", "7:7:");
        assertThat(result.migrated().sample().selected()).containsExactlyInAnyOrderElementsOf(KEYS);
        // the monolith HTTP target is never asked: the legacy rows answer through the projection
        assertThat(monolith.calls).isEmpty();
        assertThat(services.calls).hasSize(2);
        assertThat(result.coverage().events().status()).isEqualTo(Coverage.Status.NOT_COMPARED);
    }

    /**
     * Review B1: a projection that holds no rows (wrong --monolith-db, a snapshot taken before the load, an empty
     * table) expands to 0 steps. That is not a MATCH against nothing: the scenario is NOT_RUNNABLE, the note names
     * the snapshot, nothing is COMPARED, and the cut-over gate fails on it.
     */
    @Test
    void anEmptyProjectionIsNotRunnableNamesTheSnapshotAndFailsTheCutoverGate() {
        ParityRun.Catalog catalog = ParityRun.Catalog.load(CATALOG);
        ProjectionSource none = (sql, currency) -> new ProjectionSource.Projection(Map.of(),
                Map.of("database", "wrong_db", "pg_current_snapshot", "1:1:", "rowCount", "0"));
        FakeTarget services = new FakeTarget("services");

        List<ScenarioResult> results = new ParityRun(catalog, Map.of("currency", "USD", "runId", "r"))
                .withEvents(com.bank.parity.events.EventMapping.load(Path.of("src/test/resources/events-fixture/events.yaml")),
                        new FakeEventSource("oracle"), new FakeEventSource("outbox"), 0L)
                .withReadBack(com.bank.parity.state.ReadBackTable.of(Map.of()))
                .withMigrated(new MigratedScenarioExpander(none, CATALOG, "USD", "r"))
                .run(List.of(migrated()), new FakeTarget("monolith"), services, r -> { });
        ScenarioResult result = results.getFirst();
        com.bank.parity.report.ParityReport report = com.bank.parity.report.ParityReport.of(results, "r");

        assertThat(result.verdict()).isEqualTo(Verdict.NOT_RUNNABLE);
        assertThat(result.steps()).isEmpty();
        assertThat(result.note()).contains("0 rows").contains("wrong_db").contains("1:1:");
        assertThat(result.migrated()).isNotNull();
        assertThat(result.coverage().events().status()).isEqualTo(Coverage.Status.NOT_COMPARED);
        assertThat(result.coverage().state().status()).isEqualTo(Coverage.Status.NOT_COMPARED);
        assertThat(services.calls).isEmpty();
        assertThat(report.outcome(com.bank.parity.report.ParityReport.Gate.CUTOVER))
                .isEqualTo(com.bank.parity.report.ParityReport.Outcome.FAILED);
        assertThat(report.gateFailures(com.bank.parity.report.ParityReport.Gate.CUTOVER)).contains("LN-M01 NOT_RUNNABLE");
        assertThat(report.outcome(com.bank.parity.report.ParityReport.Gate.PARITY)).isEqualTo(com.bank.parity.report.ParityReport.Outcome.FAILED);
    }
}
